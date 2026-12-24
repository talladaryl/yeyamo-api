package com.yeyamo_mobile.api.feed_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.yeyamo_mobile.api.feed_service.domain.model.FeedCandidate;
import com.yeyamo_mobile.api.feed_service.application.port.FeedProjectionPort;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedMetric;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedPost;
import com.yeyamo_mobile.api.feed_service.infrastructure.client.HiddenAuthorClient;

/**
 * H1.2 - Le fil reste disponible quand user-service refuse.
 *
 * <p><strong>L'incident.</strong> {@code HiddenAuthorClient} rendait 503 des que
 * l'appel a {@code /internal/users/social/hidden} echouait, et
 * {@code FeedController} appelait ce client a chaque page. Quand les routes
 * internes de user-service se sont mises a refuser, {@code GET /api/v1/feed} a
 * rendu 503 pendant plus de trente heures : l'ecran d'accueil etait vide alors
 * que toutes les publications etaient la. Une lecture qui ne sert qu'a RETIRER
 * des publications ne doit jamais pouvoir vider le fil.</p>
 *
 * <p>Chacun des trois echelons est verifie ici, et surtout le fait qu'aucun ne
 * leve.</p>
 */
class FeedStaysAvailableWhenUserServiceRefusesTest {

    private static final String VIEWER = "viewer-1";

    /** Echelon 1 : la reponse en direct, et elle est bien mise en cache. */
    @Test
    void theLiveAnswerIsUsedAndRemembered() {
        FailingClient client = new FailingClient(Set.of("blocked-a"));
        HiddenAuthorResolver resolver = new HiddenAuthorResolver(client, new MemoryProjection());

        assertEquals(Set.of("blocked-a"), resolver.hiddenFor(VIEWER));
        assertEquals(1, client.calls);

        // Deuxieme page du meme defilement : plus aucun appel.
        assertEquals(Set.of("blocked-a"), resolver.hiddenFor(VIEWER));
        assertEquals(1, client.calls);
    }

    /**
     * Echelon 2 : en panne, la derniere reponse connue, et PAS de 503.
     *
     * <p>C'est l'assertion qui etait rouge avant le correctif : le resolveur
     * n'existait pas et le controleur propageait le 503 du client.</p>
     */
    @Test
    void whenUserServiceRefusesTheLastKnownAnswerIsServed() {
        FailingClient client = new FailingClient(Set.of("blocked-a"));
        MovingClock clock = new MovingClock();
        HiddenAuthorResolver resolver = new HiddenAuthorResolver(client, new MemoryProjection(), clock);
        resolver.hiddenFor(VIEWER);

        // Six minutes plus tard, la liste n'est plus fraiche : l'appel est
        // retente, et il echoue.
        clock.advance(java.time.Duration.ofMinutes(6));
        client.failing = true;

        Set<String> hidden = resolver.hiddenFor(VIEWER);
        assertEquals(2, client.calls, "la liste perimee doit bien avoir ete redemandee");
        assertEquals(Set.of("blocked-a"), hidden,
                "la derniere reponse connue doit continuer a fermer le fil");
    }

    /** La duree de fraicheur est bien de cinq minutes, pas davantage. */
    @Test
    void theAnswerIsKeptForFiveMinutes() {
        FailingClient client = new FailingClient(Set.of("blocked-a"));
        MovingClock clock = new MovingClock();
        HiddenAuthorResolver resolver = new HiddenAuthorResolver(client, new MemoryProjection(), clock);
        resolver.hiddenFor(VIEWER);

        clock.advance(java.time.Duration.ofMinutes(4));
        resolver.hiddenFor(VIEWER);
        assertEquals(1, client.calls, "a quatre minutes, la liste est encore fraiche");

        clock.advance(java.time.Duration.ofMinutes(2));
        resolver.hiddenFor(VIEWER);
        assertEquals(2, client.calls, "a six minutes, elle doit etre redemandee");
    }

    /**
     * Echelon 3 : sans aucune reponse connue, les blocages connus localement.
     *
     * <p>C'est le cas d'un service qui vient de demarrer pendant la panne : son
     * cache est vide, et la seule chose qu'il sait est sa propre projection.</p>
     */
    @Test
    void withoutAnyCachedAnswerTheLocalProjectionCloses() {
        FailingClient client = new FailingClient(Set.of());
        client.failing = true;
        MemoryProjection projection = new MemoryProjection();
        projection.blockAuthor(VIEWER, "blocked-b");
        projection.blockAuthor("blocked-c", VIEWER); // l'autre sens du blocage

        HiddenAuthorResolver resolver = new HiddenAuthorResolver(client, projection);

        assertEquals(Set.of("blocked-b", "blocked-c"), resolver.hiddenFor(VIEWER),
                "les deux sens du blocage doivent etre fermes");
    }

    /** Et jamais d'exception : c'est tout l'objet du correctif. */
    @Test
    void theResolverNeverThrows() {
        FailingClient client = new FailingClient(Set.of());
        client.failing = true;
        HiddenAuthorResolver resolver = new HiddenAuthorResolver(client, new MemoryProjection());

        Set<String> hidden = resolver.hiddenFor(VIEWER);
        assertTrue(hidden.isEmpty(), "rien de connu : le fil s'affiche entier");
    }

    /**
     * Un blocage pose a l'instant s'applique tout de suite (non-regression T2-A 2.2).
     *
     * <p>Le cache de cinq minutes ne doit pas faire reapparaitre les publications
     * d'un compte que le spectateur vient de bloquer : la projection de
     * {@code social.blocked} oublie sa liste.</p>
     */
    @Test
    void aFreshBlockIsNotHiddenByTheCache() {
        FailingClient client = new FailingClient(Set.of());
        MemoryProjection projection = new MemoryProjection();
        HiddenAuthorResolver resolver = new HiddenAuthorResolver(client, projection);
        assertEquals(Set.of(), resolver.hiddenFor(VIEWER));

        FeedProjectionCommandService commands =
                new FeedProjectionCommandService(projection, new NoCache(), (t, id, c, payload) -> { }, resolver);
        client.hidden = Set.of("blocked-d");
        commands.block(VIEWER, "blocked-d", true);

        assertEquals(Set.of("blocked-d"), resolver.hiddenFor(VIEWER),
                "apres un blocage, la liste doit etre redemandee");
    }

    /** Le spectateur inconnu ne declenche aucun appel. */
    @Test
    void anAnonymousViewerCostsNothing() {
        FailingClient client = new FailingClient(Set.of("blocked-a"));
        HiddenAuthorResolver resolver = new HiddenAuthorResolver(client, new MemoryProjection());
        assertSame(Set.of(), resolver.hiddenFor(null));
        assertEquals(0, client.calls);
    }

    /** Une horloge que le test fait avancer. */
    static final class MovingClock implements java.util.function.Supplier<java.time.Instant> {
        private java.time.Instant now = java.time.Instant.parse("2026-12-24T10:00:00Z");
        void advance(java.time.Duration by) { now = now.plus(by); }
        public java.time.Instant get() { return now; }
    }

    /** Un client qui peut refuser exactement comme le fait la production. */
    static final class FailingClient extends HiddenAuthorClient {
        Set<String> hidden;
        boolean failing;
        int calls;

        FailingClient(Set<String> hidden) {
            super("http://user-service:8086", "token", 1000, 2000);
            this.hidden = hidden;
        }

        @Override
        public Set<String> hiddenFor(String viewerAuthUserId) {
            calls++;
            if (failing) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "La source des blocages est indisponible");
            }
            return hidden;
        }
    }

    /** La projection locale, reduite a ce que ce test observe. */
    static final class MemoryProjection implements FeedProjectionPort {
        final Map<UUID, FeedPost> posts = new HashMap<>();
        final Map<UUID, FeedMetric> metrics = new HashMap<>();
        final List<String> blocks = new ArrayList<>();

        public void savePost(FeedPost p) { posts.put(p.postId(), p); }
        public Optional<FeedPost> findPost(UUID id) { return Optional.ofNullable(posts.get(id)); }
        public FeedMetric metric(UUID id) { return metrics.getOrDefault(id, FeedMetric.empty(id)); }
        public void saveMetric(FeedMetric m) { metrics.put(m.postId(), m); }
        public void adjustSignal(String user, UUID post, double weight) { }
        public List<FeedCandidate> candidates(int limit) { return List.of(); }
        public Map<String, Double> authorAffinities(String user) { return Map.of(); }

        @Override
        public void blockAuthor(String blocker, String blocked) {
            String pair = blocker + ">" + blocked;
            if (!blocks.contains(pair)) blocks.add(pair);
        }

        @Override
        public void unblockAuthor(String blocker, String blocked) {
            blocks.remove(blocker + ">" + blocked);
        }

        @Override
        public Set<String> locallyBlockedAuthors(String viewer) {
            Set<String> hidden = new java.util.HashSet<>();
            for (String pair : blocks) {
                String[] parts = pair.split(">");
                if (parts[0].equals(viewer)) hidden.add(parts[1]);
                if (parts[1].equals(viewer)) hidden.add(parts[0]);
            }
            return hidden;
        }
    }

    /** Un cache de pages qui ne garde rien. */
    static final class NoCache implements com.yeyamo_mobile.api.feed_service.application.port.FeedCachePort {
        public Optional<FeedPage> get(String user, int page, int size) { return Optional.empty(); }
        public void put(FeedPage page) { }
        public void invalidate() { }
    }
}
