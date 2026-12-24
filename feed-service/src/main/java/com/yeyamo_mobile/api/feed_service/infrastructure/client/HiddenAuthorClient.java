package com.yeyamo_mobile.api.feed_service.infrastructure.client;

import java.time.Duration;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Les auteurs qu'un spectateur ne doit pas voir dans son fil (T2-A 2.2).
 *
 * <p><strong>Ce qui manquait.</strong> Un blocage reel refusait l'abonnement,
 * masquait l'identite de l'auteur et fermait son profil -- mais ses publications
 * restaient dans le fil, avec « Profil indisponible » en en-tete et le contenu
 * en dessous. Le blocage doit tout fermer, le fil compris.</p>
 *
 * <p>Une seule source de verite : la route interne
 * {@code GET /internal/users/social/hidden}, deja utilisee par content-service
 * et par messaging-service. Un appel par page, jamais par publication.</p>
 *
 * <p><strong>Ce client ne decide plus de l'echec (H1.2).</strong> Il leve quand
 * user-service ne repond pas, et c'est
 * {@link com.yeyamo_mobile.api.feed_service.application.HiddenAuthorResolver} qui
 * decide quoi en faire : derniere reponse connue, puis blocages connus
 * localement. Le refus ferme de la version precedente -- 503 pour toute la page --
 * a rendu le fil indisponible plus de trente heures quand les routes internes de
 * user-service se sont mises a refuser. Le raisonnement d'alors etait faux : le
 * mobile affiche parfaitement un fil dont les auteurs restent sans nom, et une
 * lecture qui ne sert qu'a RETIRER des publications ne doit jamais pouvoir vider
 * l'ecran d'accueil.</p>
 */
@Component
public class HiddenAuthorClient {
    private static final Logger log = LoggerFactory.getLogger(HiddenAuthorClient.class);

    private final RestClient client;
    private final String internalToken;

    public HiddenAuthorClient(
            @Value("${yeyamo.user-service.base-url:http://user-service:8086}") String baseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken,
            @Value("${yeyamo.user-service.connect-timeout-ms:1000}") int connectTimeoutMs,
            @Value("${yeyamo.user-service.read-timeout-ms:2000}") int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(Math.max(200, connectTimeoutMs)));
        factory.setReadTimeout(Duration.ofMillis(Math.max(300, readTimeoutMs)));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.internalToken = internalToken == null ? "" : internalToken.trim();
    }

    /** Les comptes masques pour ce spectateur, dans les deux sens du blocage. */
    public Set<String> hiddenFor(String viewerAuthUserId) {
        if (viewerAuthUserId == null || viewerAuthUserId.isBlank()) return Set.of();
        if (internalToken.isBlank()) {
            log.error("event=FEED_INTERNAL_TOKEN_MISSING target=user-service");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "La source des blocages est indisponible");
        }
        try {
            List<String> hidden = client.get()
                    .uri(builder -> builder.path("/internal/users/social/hidden")
                            .queryParam("authUserId", viewerAuthUserId).build())
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<String>>() { });
            Set<String> result = hidden == null ? Set.of() : Set.copyOf(hidden);
            // Un nombre, jamais des identifiants : une liste de blocages est personnelle.
            log.info("event=FEED_HIDDEN_AUTHORS_RESOLVED count={}", result.size());
            return result;
        } catch (RuntimeException unavailable) {
            log.warn("event=FEED_HIDDEN_AUTHORS_UNAVAILABLE errorType={}", unavailable.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "La source des blocages est indisponible", unavailable);
        }
    }
}
