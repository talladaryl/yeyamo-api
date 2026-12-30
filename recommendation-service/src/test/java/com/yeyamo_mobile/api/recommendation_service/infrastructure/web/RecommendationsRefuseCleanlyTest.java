package com.yeyamo_mobile.api.recommendation_service.infrastructure.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/**
 * H1.3 - Les recommandations refusent proprement, et ne rendent plus 500.
 *
 * <p><strong>La cause racine, trouvee en rejouant l'appel.</strong>
 * {@code StrictJwtDecoders:75} lisait {@code jwt.getAudience().contains(...)}.
 * {@code getAudience()} rend {@code null} -- et non une liste vide -- quand la
 * revendication {@code aud} est absente : l'appel levait donc une
 * {@code NullPointerException}. Elle n'est ni une {@code JwtException}, que
 * {@code decodeWithRotation} rattrape, ni une {@code AuthenticationException},
 * que {@code ExceptionTranslationFilter} traduit : elle traversait toute la
 * chaine et le conteneur rendait 500. Dans la trace de production, la seule
 * image visible etait {@code ExceptionTranslationFilter.doFilter:126} -- qui
 * n'est que la ligne {@code chain.doFilter(request, response)}, donc l'appel du
 * reste de la chaine, et non le lieu de la faute.</p>
 *
 * <p><strong>Portee.</strong> Ce validateur est pose sur TOUS les
 * {@code JwtDecoder} de TOUS les services par
 * {@code HardeningAutoConfiguration.strictJwtDecoderPostProcessor}. Le defaut ne
 * concernait donc pas recommendation-service en particulier : n'importe quelle
 * route authentifiee de n'importe quel service rendait 500 pour un jeton sans
 * audience. Le correctif est dans le starter partage, et les deux autres
 * lectures de {@code getAudience()} du depot sont corrigees de la meme
 * maniere.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class RecommendationsRefuseCleanlyTest {

    private static final String SECRET = "test-recommendation-secret-that-is-at-least-thirty-two-bytes";
    /*
     * CORRECTION B. L'emetteur de repli du starter valait
     * « https://auth.yeyamo.internal », une valeur qui n'est emise nulle part :
     * tout service prive de son document de configuration refusait donc chaque
     * jeton pourtant valide. Il vaut desormais ce que auth-service signe, et ce
     * test signe la meme chose.
     */
    private static final String ISSUER = "yeyamo-auth";
    private static final String AUDIENCE = "yeyamo-api";

    @Autowired private MockMvc mockMvc;

    /** Sans jeton : un refus propre, et c'etait deja le cas. */
    @Test
    void withoutATokenTheAnswerIsACleanRefusal() throws Exception {
        mockMvc.perform(get("/api/v1/recommendations")).andExpect(status().isUnauthorized());
    }

    /**
     * Avec un jeton SANS audience : refus propre, plus jamais 500.
     *
     * <p>C'est l'assertion qui etait rouge : la chaine levait une
     * {@code NullPointerException} et le test recevait l'exception au lieu d'une
     * reponse.</p>
     */
    @Test
    void aTokenWithoutAnAudienceIsRefusedNotAFailure() throws Exception {
        mockMvc.perform(get("/api/v1/recommendations")
                        .header("Authorization", "Bearer " + token(null, ISSUER)))
                .andExpect(status().isUnauthorized());
    }

    /** Avec une MAUVAISE audience : le meme refus propre. */
    @Test
    void aTokenWithTheWrongAudienceIsRefused() throws Exception {
        mockMvc.perform(get("/api/v1/recommendations")
                        .header("Authorization", "Bearer " + token("un-autre-public", ISSUER)))
                .andExpect(status().isUnauthorized());
    }

    /** Avec un jeton complet : la route repond. */
    @Test
    void aCompleteTokenIsAccepted() throws Exception {
        mockMvc.perform(get("/api/v1/recommendations")
                        .header("Authorization", "Bearer " + token(AUDIENCE, ISSUER)))
                .andExpect(status().isOk());
    }

    /** Le plan d'aventure suit exactement la meme regle. */
    @Test
    void theAdventurePlanRouteFollowsTheSameRule() throws Exception {
        mockMvc.perform(get("/api/v1/explore/adventure-plans")
                        .header("Authorization", "Bearer " + token(null, ISSUER)))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/explore/adventure-plans")
                        .header("Authorization", "Bearer " + token(AUDIENCE, ISSUER)))
                .andExpect(status().isOk());
    }

    /**
     * L'apercu d'un plan, qui est une ecriture : refus propre lui aussi.
     *
     * <p>Un corps invalide resterait un 400 ; ce qui est verifie ici est qu'un
     * jeton sans audience ne passe pas pour une erreur du serveur.</p>
     */
    @Test
    void theAdventurePreviewRefusesCleanlyToo() throws Exception {
        mockMvc.perform(post("/api/v1/explore/adventure-plans/preview")
                        .header("Authorization", "Bearer " + token(null, ISSUER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    /** Un jeton HS256 signe avec le secret des tests. */
    private String token(String audience, String issuer) throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .subject("viewer-1")
                .issuer(issuer)
                .claim("role", "EXPLORER")
                .issueTime(new Date())
                .expirationTime(new Date(System.currentTimeMillis() + 600_000));
        if (audience != null) {
            claims.audience(audience);
        }
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }
}
