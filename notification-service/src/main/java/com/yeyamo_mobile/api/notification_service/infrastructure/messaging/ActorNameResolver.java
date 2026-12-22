package com.yeyamo_mobile.api.notification_service.infrastructure.messaging;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Le nom affiche de la personne a l'origine d'une action (CP 8.2).
 *
 * <p>Constat de Daryl : les notifications disaient « 52 vous avez recu un
 * message » et « 1 vous avez un nouvel abonne ». Les modeles substituaient
 * {@code {{senderId}}} et {@code {{userId}}} -- des identifiants bruts -- parce
 * qu'aucun evenement ne porte de nom et qu'aucune route ne permettait d'en
 * resoudre un sans jeton de visiteur.</p>
 *
 * <p>Trois garde-fous, dans cet ordre :</p>
 * <ol>
 *   <li><strong>Un cache court</strong>, dix minutes : un nom change rarement,
 *       et une rafale de messages d'une meme personne ne doit pas produire une
 *       rafale de requetes.</li>
 *   <li><strong>Des delais courts</strong> -- connexion 1 s, lecture 2 s, aucune
 *       nouvelle tentative : la notification est un travail de fond, elle ne doit
 *       jamais retenir un fil de requete sur la lenteur d'un voisin.</li>
 *   <li><strong>Un repli nomme</strong> : « Quelqu'un », jamais un identifiant.
 *       La notification part quand meme -- un nom manquant ne vaut pas de perdre
 *       le message.</li>
 * </ol>
 *
 * <p>Aucun nom, aucune adresse et aucun identifiant de personne n'est journalise
 * ici : seuls le nombre demande et le nombre resolu le sont.</p>
 */
@Component
public class ActorNameResolver {

    /** Ce qui s'affiche quand le nom reste introuvable. Jamais un identifiant. */
    public static final String UNKNOWN_ACTOR = "Quelqu'un";

    private static final Logger log = LoggerFactory.getLogger(ActorNameResolver.class);

    private final RestClient client;
    private final String token;
    private final Duration ttl;
    private final Map<String, CachedName> cache = new ConcurrentHashMap<>();

    public ActorNameResolver(RestClient.Builder builder,
            @Value("${yeyamo.services.user.url:http://user-service:8086}") String userServiceUrl,
            @Value("${yeyamo.security.internal-token:}") String token,
            @Value("${notification.identities.connect-timeout-ms:1000}") int connectTimeoutMs,
            @Value("${notification.identities.read-timeout-ms:2000}") int readTimeoutMs,
            @Value("${notification.identities.cache-ttl-minutes:10}") int cacheTtlMinutes) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(Math.max(200, connectTimeoutMs)));
        factory.setReadTimeout(Duration.ofMillis(Math.max(300, readTimeoutMs)));
        this.client = builder.baseUrl(userServiceUrl).requestFactory(factory).build();
        this.token = token == null ? "" : token;
        this.ttl = Duration.ofMinutes(Math.max(1, cacheTtlMinutes));
    }

    /** Le nom d'un compte, ou {@link #UNKNOWN_ACTOR}. Jamais null, jamais un identifiant. */
    public String nameOf(String authUserId) {
        if (authUserId == null || authUserId.isBlank()) return UNKNOWN_ACTOR;
        return namesOf(List.of(authUserId)).getOrDefault(authUserId, UNKNOWN_ACTOR);
    }

    /**
     * Les noms d'un lot, cache compris.
     *
     * <p>Rend une entree par identifiant demande : un compte introuvable porte
     * {@link #UNKNOWN_ACTOR}, de sorte qu'aucun appelant n'ait a traiter
     * l'absence.</p>
     */
    public Map<String, String> namesOf(List<String> authUserIds) {
        Map<String, String> resolved = new LinkedHashMap<>();
        if (authUserIds == null || authUserIds.isEmpty()) return resolved;

        Instant now = Instant.now();
        List<String> missing = new ArrayList<>();
        for (String id : authUserIds) {
            if (id == null || id.isBlank()) continue;
            CachedName cached = cache.get(id);
            if (cached != null && cached.expiresAt().isAfter(now)) {
                resolved.put(id, cached.name());
            } else if (!missing.contains(id)) {
                missing.add(id);
            }
        }
        if (!missing.isEmpty()) {
            resolved.putAll(fetch(missing, now));
        }
        for (String id : authUserIds) {
            if (id != null && !id.isBlank()) resolved.putIfAbsent(id, UNKNOWN_ACTOR);
        }
        return resolved;
    }

    private Map<String, String> fetch(List<String> authUserIds, Instant now) {
        Map<String, String> found = new LinkedHashMap<>();
        if (token.isBlank()) {
            // Faute de configuration, pas de faute de la personne : la
            // notification part avec le repli plutot que d'etre perdue.
            log.warn("event=NOTIFICATION_IDENTITY_TOKEN_MISSING requested={}", authUserIds.size());
            return found;
        }
        try {
            List<DisplayName> names = client.get()
                    .uri(uri -> uri.path("/internal/users/display-names")
                            .queryParam("authUserIds", authUserIds.toArray())
                            .build())
                    .header("X-Internal-Token", token)
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<DisplayName>>() { });
            if (names != null) {
                for (DisplayName name : names) {
                    if (name == null || name.authUserId() == null) continue;
                    String display = name.displayName() == null || name.displayName().isBlank()
                            ? UNKNOWN_ACTOR : name.displayName();
                    found.put(name.authUserId(), display);
                    cache.put(name.authUserId(), new CachedName(display, now.plus(ttl)));
                }
            }
            log.info("event=NOTIFICATION_IDENTITIES_RESOLVED requested={} resolved={}",
                    authUserIds.size(), found.size());
        } catch (RuntimeException exception) {
            // Le nom seul manque : la notification part quand meme, avec le repli.
            log.warn("event=NOTIFICATION_IDENTITIES_UNAVAILABLE requested={} cause={}",
                    authUserIds.size(), exception.getClass().getSimpleName());
        }
        return found;
    }

    /** La forme rendue par {@code GET /internal/users/display-names}. */
    public record DisplayName(String authUserId, String displayName) { }

    private record CachedName(String name, Instant expiresAt) { }
}
