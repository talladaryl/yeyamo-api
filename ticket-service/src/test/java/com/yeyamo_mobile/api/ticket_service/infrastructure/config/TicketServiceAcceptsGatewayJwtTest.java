package com.yeyamo_mobile.api.ticket_service.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;

import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.yeyamo.security.hardening.StrictJwtDecoders;

/**
 * CORRECTION B -- ticket-service accepte le jeton que la passerelle transmet.
 *
 * <p><strong>La cause racine.</strong> auth-service signe ses jetons avec
 * {@code iss = yeyamo-auth} (cloud-conf-yeyamo/auth-service.properties:34) et
 * {@code aud = yeyamo-api}. L'emetteur attendu par un service vient de
 * {@code jwt.issuer}, qui n'existait QUE dans le document partage du
 * config-server. Or ticket-service importait ce document avec
 * {@code optional:configserver:} et {@code fail-fast=false} : une lecture
 * refusee -- config-server exige une authentification de base -- etait
 * SILENCIEUSE. Le decodeur retombait alors sur le repli code dans le starter,
 * {@code https://auth.yeyamo.internal}, qui n'est emis nulle part. Chaque jeton
 * valide, signe du bon secret, etait donc refuse en 401.</p>
 *
 * <p>Ce test prouve les deux sens : avec l'emetteur deploye le jeton passe, et
 * avec l'ancien repli le MEME jeton est refuse.</p>
 */
class TicketServiceAcceptsGatewayJwtTest {

    /** Trente-deux octets au moins, comme la validation du service l'exige. */
    private static final String SECRET = "une-cle-de-test-de-quarante-octets-au-moins!!";
    private static final String DEPLOYED_ISSUER = "yeyamo-auth";
    private static final String DEPLOYED_AUDIENCE = "yeyamo-api";
    /** Le repli qui etait code dans le starter, et qui refusait tout. */
    private static final String PHANTOM_ISSUER = "https://auth.yeyamo.internal";

    /** Un jeton forme exactement comme celui de auth-service. */
    private static String gatewayToken() throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("5")
                .issuer(DEPLOYED_ISSUER)
                .audience(DEPLOYED_AUDIENCE)
                .claim("roles", List.of("PARTNER"))
                .claim("country", "CM")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(15, ChronoUnit.MINUTES)))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256")));
        return jwt.serialize();
    }

    /** Le decodeur tel que ticket-service le construit apres la correction. */
    private static JwtDecoder decoder(String issuer) {
        return StrictJwtDecoders.create(SECRET, "", "", issuer, DEPLOYED_AUDIENCE);
    }

    @Test
    @DisplayName("Un jeton de la passerelle est accepté, avec son sujet et ses rôles")
    void gatewayTokenIsAccepted() throws Exception {
        Jwt decoded = decoder(DEPLOYED_ISSUER).decode(gatewayToken());

        assertAll(
                () -> assertEquals("5", decoded.getSubject()),
                () -> assertEquals(DEPLOYED_ISSUER, decoded.getClaimAsString("iss")),
                () -> assertEquals(List.of("PARTNER"), decoded.getClaimAsStringList("roles")));
    }

    /** Le défaut, reproduit : l'ancien repli refuse le jeton pourtant valide. */
    @Test
    @DisplayName("L'ancien repli d'émetteur refusait ce même jeton")
    void thePhantomIssuerRefusedTheSameToken() throws Exception {
        String token = gatewayToken();

        assertThrows(JwtException.class, () -> decoder(PHANTOM_ISSUER).decode(token));
    }

    /** La rotation de secret : un jeton signé de l'ancien secret passe encore. */
    @Test
    @DisplayName("Un jeton de l'ancien secret passe par jwt.previous-secrets")
    void rotationIsHonoured() throws Exception {
        String current = "un-autre-secret-de-plus-de-trente-deux-octets";
        JwtDecoder withRotation = StrictJwtDecoders.create(current, SECRET, "",
                DEPLOYED_ISSUER, DEPLOYED_AUDIENCE);

        assertEquals("5", withRotation.decode(gatewayToken()).getSubject());
        // Sans la rotation, le meme jeton est refuse : c'est ce que faisait le
        // decodeur fabrique a la main, qui ne lisait pas cette cle.
        assertThrows(JwtException.class,
                () -> StrictJwtDecoders.create(current, "", "", DEPLOYED_ISSUER, DEPLOYED_AUDIENCE)
                        .decode(gatewayToken()));
    }

    /**
     * La chaine est la MEME que celle des autres services, et elle est lisible.
     *
     * <p>Le fichier fabriquait un {@code NimbusJwtDecoder} nu : le comportement
     * reel venait du post-processeur du starter, mais rien ne le disait.</p>
     */
    @Test
    @DisplayName("Le décodeur du service passe par le starter partagé")
    void theServiceBuildsItsDecoderWithTheSharedStarter() throws Exception {
        String body = Files.readString(Path.of("src", "main", "java", "com", "yeyamo_mobile", "api",
                "ticket_service", "infrastructure", "config", "SecurityConfig.java"),
                StandardCharsets.UTF_8);

        assertAll(
                () -> assertTrue(body.contains("StrictJwtDecoders.create("),
                        "le decodeur doit venir du starter partage"),
                () -> assertTrue(body.contains("jwt.previous-secrets"),
                        "la rotation de secret doit etre prise en compte"),
                () -> assertTrue(body.contains("getRequiredProperty(\"jwt.secret\")"),
                        "le secret doit rester obligatoire"),
                () -> assertTrue(!body.contains("NimbusJwtDecoder"),
                        "plus de decodeur fabrique a la main"));
    }

    /** Les quatre clés sont posées dans le fichier du service, pas seulement à distance. */
    @Test
    @DisplayName("L'émetteur et l'audience ne dépendent plus du seul document partagé")
    void issuerAndAudienceArePinnedLocally() throws Exception {
        String body = Files.readString(Path.of("src", "main", "resources", "application.properties"),
                StandardCharsets.UTF_8);

        assertAll(
                () -> assertTrue(body.contains("jwt.issuer=${JWT_ISSUER:yeyamo-auth}")),
                () -> assertTrue(body.contains("jwt.audience=${JWT_AUDIENCE:yeyamo-api}")),
                () -> assertTrue(body.contains("jwt.previous-secrets=${JWT_PREVIOUS_SECRETS:}")),
                // L'adresse est celle du service, plus celle de la machine locale.
                () -> assertTrue(!body.contains("localhost:8888")),
                () -> assertTrue(body.contains("${CONFIG_SERVER_URL:http://config-server:8080}")),
                () -> assertTrue(body.contains("spring.cloud.config.fail-fast=true")),
                () -> assertTrue(body.contains("spring.cloud.config.username=${CONFIG_SERVER_USERNAME}")),
                () -> assertTrue(body.contains("spring.cloud.config.password=${CONFIG_SERVER_PASSWORD}")));
    }
}
