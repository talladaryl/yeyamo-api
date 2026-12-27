package com.yeyamo_mobile.api.interaction_service.infrastructure.client;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Les publications d'un auteur, lues chez leur proprietaire (P4).
 *
 * <p><strong>Pourquoi cet appel existe.</strong> Le profil doit afficher le total
 * des j'aime RECUS. Les j'aime vivent ici -- {@code interaction_relations}, type
 * {@code LIKE} -- mais cette table ne porte que {@code post_id} : elle ne sait pas
 * QUI a publie. L'auteur vit chez content-service. Les deux seules autres issues
 * seraient de dupliquer l'auteur dans chaque ligne de j'aime, avec la migration et
 * le rattrapage que cela suppose, ou de compter publication par publication. Un
 * appel par LECTURE de profil, mis en cache, coute moins que les deux.</p>
 *
 * <p><strong>Refus ouvert.</strong> Une panne de content-service ne doit pas
 * casser un profil : l'appel rend une liste vide, le total s'affiche a zero, et
 * rien n'est ecrit en cache -- la prochaine lecture retentera. Afficher un zero
 * provisoire vaut mieux qu'une page en erreur.</p>
 *
 * <p>Le journal ne porte qu'un identifiant de compte et un compte de lignes :
 * jamais une legende, jamais un media.</p>
 */
@Component
public class AuthorPostsClient {
    private static final Logger log = LoggerFactory.getLogger(AuthorPostsClient.class);

    private final RestClient client;
    private final String internalToken;

    public AuthorPostsClient(
            @Value("${yeyamo.content-service.base-url:http://content-service:8090}") String baseUrl,
            @Value("${yeyamo.security.internal-token:}") String internalToken,
            @Value("${yeyamo.content-service.connect-timeout-ms:1000}") int connectTimeoutMs,
            @Value("${yeyamo.content-service.read-timeout-ms:3000}") int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(Math.max(200, connectTimeoutMs)));
        factory.setReadTimeout(Duration.ofMillis(Math.max(300, readTimeoutMs)));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.internalToken = internalToken == null ? "" : internalToken.trim();
    }

    /** Les identifiants des publications PUBLIEES de ce compte. Vide si rien n'est lisible. */
    public List<UUID> publishedPostIdsOf(String authorId) {
        if (authorId == null || authorId.isBlank()) {
            return List.of();
        }
        if (internalToken.isBlank()) {
            log.error("event=INTERACTION_INTERNAL_TOKEN_MISSING target=content-service");
            return List.of();
        }
        try {
            Map<?, ?> body = client.get()
                    .uri("/internal/posts/author/{authorId}/published-ids", authorId)
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(Map.class);
            if (body == null || !(body.get("postIds") instanceof List<?> ids)) {
                return List.of();
            }
            return ids.stream()
                    .map(value -> {
                        try {
                            return UUID.fromString(String.valueOf(value));
                        } catch (RuntimeException ignored) {
                            return null;
                        }
                    })
                    .filter(java.util.Objects::nonNull)
                    .toList();
        } catch (RuntimeException failure) {
            log.warn("event=INTERACTION_AUTHOR_POSTS_UNAVAILABLE reason={}", failure.getClass().getSimpleName());
            return List.of();
        }
    }

    /**
     * Le proprietaire d'une publication, pour invalider le bon total (P4).
     *
     * <p>Appele a chaque j'aime pose ou retire. {@code null} quand la reponse
     * n'arrive pas : le total reste alors en cache jusqu'a l'expiration de son
     * delai, ce qui est preferable a un echec du j'aime lui-meme.</p>
     */
    public String ownerOf(UUID postId) {
        if (postId == null || internalToken.isBlank()) {
            return null;
        }
        try {
            Map<?, ?> body = client.get()
                    .uri("/internal/posts/{postId}/owner", postId)
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(Map.class);
            Object owner = body == null ? null : body.get("ownerAuthUserId");
            return owner == null ? null : String.valueOf(owner);
        } catch (RuntimeException failure) {
            log.debug("event=INTERACTION_POST_OWNER_UNAVAILABLE reason={}", failure.getClass().getSimpleName());
            return null;
        }
    }
}
