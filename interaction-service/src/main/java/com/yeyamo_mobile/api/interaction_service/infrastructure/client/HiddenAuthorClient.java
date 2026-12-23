package com.yeyamo_mobile.api.interaction_service.infrastructure.client;

import java.time.Duration;
import java.util.List;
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

/**
 * Les comptes dont un spectateur ne doit pas lire les commentaires (T2-A 2.2).
 *
 * <p><strong>Ce qui manquait.</strong> Un blocage reel refusait l'abonnement,
 * masquait l'identite de l'auteur, fermait son profil et -- depuis T2-A -- le
 * retire du fil et de la messagerie. Ses COMMENTAIRES, eux, restaient lisibles
 * sous chaque publication, avec « Profil indisponible » pour seule
 * difference.</p>
 *
 * <p>Une seule source de verite : la route interne
 * {@code GET /internal/users/social/hidden}, la meme que content-service,
 * feed-service et messaging-service. Un appel par liste de commentaires, jamais
 * par commentaire.</p>
 *
 * <p><strong>Refus ouvert, et c'est delibere.</strong> Contrairement a l'envoi
 * d'un message, lire un commentaire ne cree rien. Une panne de user-service rend
 * donc la liste SANS filtre plutot que de vider la section commentaires d'une
 * publication : le pire cas est qu'un commentaire d'un compte bloque reste
 * visible quelques secondes, sous un nom deja remplace par « Profil
 * indisponible ». Fermer ici viderait une section entiere a chaque hoquet du
 * voisin, pour un gain nul.</p>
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
            log.error("event=INTERACTION_INTERNAL_TOKEN_MISSING target=user-service");
            return Set.of();
        }
        try {
            List<String> hidden = client.get()
                    .uri(builder -> builder.path("/internal/users/social/hidden")
                            .queryParam("authUserId", viewerAuthUserId).build())
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<String>>() { });
            Set<String> result = hidden == null ? Set.of() : Set.copyOf(hidden);
            // Un nombre, jamais des identifiants.
            log.info("event=INTERACTION_HIDDEN_AUTHORS_RESOLVED count={}", result.size());
            return result;
        } catch (RuntimeException unavailable) {
            log.warn("event=INTERACTION_HIDDEN_AUTHORS_UNAVAILABLE errorType={}",
                    unavailable.getClass().getSimpleName());
            return Set.of();
        }
    }

    /** Refuse l'ecriture quand un blocage s'applique. Reserve aux ecritures. */
    public void requireNotHidden(String viewerAuthUserId, String otherAuthUserId) {
        if (viewerAuthUserId == null || otherAuthUserId == null) return;
        if (viewerAuthUserId.equals(otherAuthUserId)) return;
        if (hiddenFor(viewerAuthUserId).contains(otherAuthUserId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "INTERACTION_BLOCKED");
        }
    }
}
