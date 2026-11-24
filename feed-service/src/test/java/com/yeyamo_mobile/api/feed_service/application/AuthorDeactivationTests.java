package com.yeyamo_mobile.api.feed_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.feed_service.application.port.FeedCachePort;
import com.yeyamo_mobile.api.feed_service.application.port.FeedProjectionPort;
import com.yeyamo_mobile.api.feed_service.domain.model.AuthorLifecycleState;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedCandidate;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedMetric;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedPost;
import com.yeyamo_mobile.api.feed_service.domain.model.PostFeedbackSignal;

/**
 * Le cycle de vie d'un auteur, côté Feed.
 *
 * <p>Ce qui est pincé ici : l'ordre des événements, le caractère absorbant de
 * l'effacement, l'invalidation du cache, et le fait que l'effacement supprime
 * les données de personnalisation du spectateur sans toucher aux publications —
 * celles-ci disparaissent par {@code content.post.deleted}, que ce service
 * consomme déjà.</p>
 */
class AuthorDeactivationTests {

    private static final String AUTHOR = "author-42";
    private static final Instant NOW = Instant.parse("2026-11-17T10:00:00Z");

    private static Instant later(int minutes) {
        return NOW.plusSeconds(minutes * 60L);
    }

    private final List<String> events = new ArrayList<>();
    private MemoryProjection projection;
    private CounterCache cache;
    private FeedProjectionCommandService commands;

    @BeforeEach
    void setup() {
        events.clear();
        projection = new MemoryProjection();
        cache = new CounterCache();
        commands = new FeedProjectionCommandService(projection, cache,
                (type, id, correlation, payload) -> events.add(type));
    }

    // ---- masquage ---------------------------------------------------------

    @Test
    void maskingHidesTheAuthorAndDropsTheCachedPages() {
        assertTrue(commands.maskAuthor(AUTHOR, NOW));

        assertTrue(projection.lifecycles.get(AUTHOR).masked());
        assertFalse(projection.lifecycles.get(AUTHOR).erased());
        // Les pages en cache précèdent l'événement et contiendraient encore ses
        // publications.
        assertEquals(1, cache.invalidations);
    }

    @Test
    void cancellingRestoresTheAuthor() {
        commands.maskAuthor(AUTHOR, NOW);

        assertTrue(commands.unmaskAuthor(AUTHOR, later(5)));

        assertFalse(projection.lifecycles.get(AUTHOR).masked());
        assertEquals(2, cache.invalidations);
    }

    @Test
    void maskingIsIdempotent() {
        assertTrue(commands.maskAuthor(AUTHOR, NOW));
        assertTrue(commands.maskAuthor(AUTHOR, NOW));

        assertEquals(1, projection.lifecycles.size());
        assertTrue(projection.lifecycles.get(AUTHOR).masked());
    }

    @Test
    void aBlankIdentifierIsRefusedWithoutTouchingAnything() {
        assertFalse(commands.maskAuthor(null, NOW));
        assertFalse(commands.maskAuthor("   ", NOW));

        assertTrue(projection.lifecycles.isEmpty());
        assertEquals(0, cache.invalidations);
    }

    // ---- ordre des événements ---------------------------------------------

    @Test
    void aLateDeletionRequestNeverRemasksAReactivatedAccount() {
        commands.maskAuthor(AUTHOR, NOW);
        commands.unmaskAuthor(AUTHOR, later(5));

        // Le user.deletion_requested revient, en retard : il ne doit plus rien
        // masquer, sinon le Feed resterait vide pour un compte réactivé.
        assertFalse(commands.maskAuthor(AUTHOR, NOW));

        assertFalse(projection.lifecycles.get(AUTHOR).masked());
    }

    @Test
    void aLateCancellationNeverUnmasksAFreshlyMaskedAccount() {
        commands.maskAuthor(AUTHOR, later(5));

        assertFalse(commands.unmaskAuthor(AUTHOR, NOW));

        assertTrue(projection.lifecycles.get(AUTHOR).masked());
    }

    @Test
    void aNewerEventIsStillApplied() {
        commands.maskAuthor(AUTHOR, NOW);
        commands.unmaskAuthor(AUTHOR, later(5));

        assertTrue(commands.maskAuthor(AUTHOR, later(10)));
        assertTrue(projection.lifecycles.get(AUTHOR).masked());
    }

    @Test
    void anEventWithoutADateKeepsTheOldBehaviour() {
        assertTrue(commands.maskAuthor(AUTHOR, null));
        assertTrue(commands.unmaskAuthor(AUTHOR, null));
        assertFalse(projection.lifecycles.get(AUTHOR).masked());
    }

    // ---- effacement -------------------------------------------------------

    @Test
    void erasureRemovesThePersonalisationDataAndKeepsTheAuthorMasked() {
        projection.signals.put(AUTHOR + ":post-1", 2d);
        projection.feedback.put(AUTHOR + ":post-2", PostFeedbackSignal.NOT_INTERESTED);

        commands.eraseAuthor(AUTHOR, later(2));

        // Les données de personnalisation du spectateur partent.
        assertTrue(projection.signals.isEmpty());
        assertTrue(projection.feedback.isEmpty());
        // L'auteur reste masqué, et devient absorbant.
        assertTrue(projection.lifecycles.get(AUTHOR).masked());
        assertTrue(projection.lifecycles.get(AUTHOR).erased());
        assertEquals(List.of("feed.account.erased"), events);
    }

    @Test
    void erasureNeverTouchesThePostsThemselves() {
        // Les publications disparaissent par content.post.deleted, que ce
        // service consomme déjà : savePost met alors available à faux. Rien
        // n'est supprimé ici côté publications.
        projection.posts.put(UUID.randomUUID(), "une publication");

        commands.eraseAuthor(AUTHOR, later(2));

        assertEquals(1, projection.posts.size());
    }

    @Test
    void erasureIsAbsorbingEvenAgainstALaterCancellation() {
        commands.eraseAuthor(AUTHOR, later(2));

        assertFalse(commands.unmaskAuthor(AUTHOR, later(99)));
        assertTrue(projection.lifecycles.get(AUTHOR).masked());
    }

    @Test
    void replayingTheErasureEmitsNothingMore() {
        commands.eraseAuthor(AUTHOR, later(2));
        events.clear();

        commands.eraseAuthor(AUTHOR, later(2));

        assertTrue(events.isEmpty());
    }

    // ---- outillage --------------------------------------------------------

    /** Projection en mémoire, qui retient l'état du cycle de vie. */
    private static class MemoryProjection implements FeedProjectionPort {
        final Map<String, AuthorLifecycleState> lifecycles = new HashMap<>();
        final Map<String, Double> signals = new HashMap<>();
        final Map<String, PostFeedbackSignal> feedback = new HashMap<>();
        final Map<UUID, String> posts = new HashMap<>();

        public void savePost(FeedPost post) {
            posts.put(post.postId(), post.caption());
        }

        public Optional<FeedPost> findPost(UUID id) {
            return Optional.empty();
        }

        public FeedMetric metric(UUID id) {
            return FeedMetric.empty(id);
        }

        public void saveMetric(FeedMetric metric) {
        }

        public void adjustSignal(String user, UUID post, double weight) {
            signals.merge(user + ":" + post, weight, Double::sum);
        }

        public List<FeedCandidate> candidates(int limit) {
            return List.of();
        }

        public Map<String, Double> authorAffinities(String user) {
            return Map.of();
        }

        @Override
        public AuthorLifecycleState authorLifecycle(String authorId) {
            return lifecycles.getOrDefault(authorId, AuthorLifecycleState.UNKNOWN);
        }

        @Override
        public void saveAuthorLifecycle(String authorId, boolean masked, boolean erased, Instant lastEventAt) {
            lifecycles.put(authorId, new AuthorLifecycleState(masked, erased, lastEventAt));
        }

        @Override
        public int deleteViewerSignals(String viewerId) {
            int before = signals.size();
            signals.keySet().removeIf(key -> key.startsWith(viewerId + ":"));
            return before - signals.size();
        }

        @Override
        public int deleteViewerFeedback(String viewerId) {
            int before = feedback.size();
            feedback.keySet().removeIf(key -> key.startsWith(viewerId + ":"));
            return before - feedback.size();
        }
    }

    private static class CounterCache implements FeedCachePort {
        int invalidations;

        public Optional<FeedPage> get(String user, int page, int size) {
            return Optional.empty();
        }

        public void put(FeedPage page) {
        }

        public void invalidate() {
            invalidations++;
        }
    }
}
