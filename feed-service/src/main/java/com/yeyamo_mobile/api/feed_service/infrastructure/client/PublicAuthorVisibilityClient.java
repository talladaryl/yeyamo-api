package com.yeyamo_mobile.api.feed_service.infrastructure.client;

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
 * Quels auteurs acceptent d'etre lus par un visiteur anonyme (T2-A, contrôle 1).
 *
 * <p><strong>Le trou ferme.</strong> {@code /api/v1/public/feed} et
 * {@code /api/v1/public/feed/users/{id}/posts} sont declares {@code permitAll}
 * dans {@code SecurityConfig} : ils repondent SANS JETON. Ils rendaient donc les
 * publications d'un compte prive a qui le demandait, y compris depuis un
 * navigateur. Tant que l'en-tete d'un profil prive etait refuse d'un 403, rien
 * dans l'application n'y conduisait ; la route, elle, etait ouverte depuis le
 * debut.</p>
 *
 * <p>Un seul appel par page, par LOT : le fil public rend jusqu'a cinquante
 * publications, et un appel par auteur ferait dependre le fil public de
 * cinquante allers-retours.</p>
 *
 * <p><strong>Refus ferme.</strong> Une verification impossible rend 503, jamais
 * une page apparemment valide : le fil public est anonyme, donc le cout d'une
 * fuite y est maximal. C'est la meme convention que
 * {@link UserServiceFollowingAuthorClient}.</p>
 */
@Component
public class PublicAuthorVisibilityClient {
    private static final Logger log = LoggerFactory.getLogger(PublicAuthorVisibilityClient.class);

    private final RestClient client;
    private final String internalToken;

    public PublicAuthorVisibilityClient(
            @Value("${yeyamo.user-service.base-url:http://user-service:8086}") String baseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken,
            @Value("${yeyamo.user-service.connect-timeout-ms:1000}") int connectTimeoutMs,
            @Value("${yeyamo.user-service.read-timeout-ms:2000}") int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(Math.max(200, connectTimeoutMs)));
        factory.setReadTimeout(Duration.ofMillis(Math.max(300, readTimeoutMs)));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.internalToken = internalToken == null ? "" : internalToken;
    }

    /** Parmi ces auteurs, ceux dont le contenu est PUBLIC. */
    public Set<String> publicAuthors(List<String> authorIds) {
        if (authorIds == null || authorIds.isEmpty()) return Set.of();
        List<String> requested = authorIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
        if (requested.isEmpty()) return Set.of();
        if (internalToken.isBlank()) {
            log.error("event=PUBLIC_FEED_INTERNAL_TOKEN_MISSING target=user-service");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "La visibilité des auteurs est indisponible");
        }
        try {
            List<String> allowed = client.get()
                    .uri(builder -> builder.path("/internal/users/social/public-authors")
                            .queryParam("authUserIds", requested).build())
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<String>>() { });
            Set<String> result = allowed == null ? Set.of() : Set.copyOf(allowed);
            // Des nombres, jamais des identifiants.
            log.info("event=PUBLIC_FEED_AUTHORS_RESOLVED requested={} public={}", requested.size(), result.size());
            return result;
        } catch (RuntimeException unavailable) {
            log.warn("event=PUBLIC_FEED_AUTHORS_UNAVAILABLE errorType={}", unavailable.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "La visibilité des auteurs est indisponible", unavailable);
        }
    }
}
