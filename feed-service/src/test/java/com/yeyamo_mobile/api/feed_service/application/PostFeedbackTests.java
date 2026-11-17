package com.yeyamo_mobile.api.feed_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.feed_service.application.port.FeedCachePort;
import com.yeyamo_mobile.api.feed_service.application.port.FeedProjectionPort;
import com.yeyamo_mobile.api.feed_service.application.ranking.PersonalizedRankingStrategy;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedCandidate;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedMetric;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedPost;
import com.yeyamo_mobile.api.feed_service.domain.model.PostFeedbackSignal;

/**
 * « Intéressé » et « Pas intéressé ».
 *
 * <p>Les deux gestes partagent un endpoint et une table, mais rien d'autre :
 * l'un écarte une publication pour un seul porteur, l'autre ne cache rien et
 * alimente l'affinité. Ces tests tiennent cette distinction, et le fait que les
 * deux audiences consultent bien l'exclusion.</p>
 */
class PostFeedbackTests {

    // ---- l'enregistrement -------------------------------------------------

    @Test
    void notInterestedIsRecordedAndNeverCountsAgainstTheAuthor() {
        MemoryProjection projection = new MemoryProjection();
        CounterCache cache = new CounterCache();
        List<String> events = new ArrayList<>();
        FeedProjectionCommandService commands = new FeedProjectionCommandService(projection, cache,
                (type, id, correlation, payload) -> events.add(type));
        UUID post = UUID.randomUUID();

        commands.feedback("viewer-1", post, PostFeedbackSignal.NOT_INTERESTED);

        assertEquals(PostFeedbackSignal.NOT_INTERESTED, projection.feedback.get("viewer-1:" + post));
        // Écarter une publication ne doit pas peser contre son auteur : ses
        // autres publications restent visibles et classées comme avant.
        assertTrue(projection.signals.isEmpty());
        // La page en cache précède l'avis et contiendrait encore la carte.
        assertEquals(1, cache.invalidations);
        assertEquals(List.of("feed.post.feedback_recorded"), events);
    }

    @Test
    void interestedFeedsTheAffinityWithoutHidingAnything() {
        MemoryProjection projection = new MemoryProjection();
        FeedProjectionCommandService commands = new FeedProjectionCommandService(projection, new CounterCache(),
                (type, id, correlation, payload) -> {
                });
        UUID post = UUID.randomUUID();

        commands.feedback("viewer-1", post, PostFeedbackSignal.INTERESTED);

        assertEquals(PostFeedbackSignal.INTERESTED, projection.feedback.get("viewer-1:" + post));
        // Même poids qu'un « j'aime » : c'est le même geste exprimé autrement.
        assertEquals(2d, projection.signals.get("viewer-1:" + post));
    }

    @Test
    void theLastSignalWins() {
        MemoryProjection projection = new MemoryProjection();
        FeedProjectionCommandService commands = new FeedProjectionCommandService(projection, new CounterCache(),
                (type, id, correlation, payload) -> {
                });
        UUID post = UUID.randomUUID();

        commands.feedback("viewer-1", post, PostFeedbackSignal.NOT_INTERESTED);
        commands.feedback("viewer-1", post, PostFeedbackSignal.INTERESTED);

        // Une seule ligne par couple (porteur, publication) : revenir sur un
        // « Pas intéressé » doit suffire à faire revenir la publication.
        assertEquals(1, projection.feedback.size());
        assertEquals(PostFeedbackSignal.INTERESTED, projection.feedback.get("viewer-1:" + post));
    }

    @Test
    void anotherViewerIsUnaffected() {
        MemoryProjection projection = new MemoryProjection();
        FeedProjectionCommandService commands = new FeedProjectionCommandService(projection, new CounterCache(),
                (type, id, correlation, payload) -> {
                });
        UUID post = UUID.randomUUID();

        commands.feedback("viewer-1", post, PostFeedbackSignal.NOT_INTERESTED);

        assertNull(projection.feedback.get("viewer-2:" + post));
    }

    // ---- les deux audiences ----------------------------------------------

    @Test
    void anExcludedPostLeavesTheForYouAudience() {
        ExclusionProjection projection = new ExclusionProjection();
        UUID hidden = projection.posts.getFirst().post().postId();
        projection.excluded.put("viewer-1", Set.of(hidden));

        FeedPage page = service(projection).feed("viewer-1", 0, 20, "corr-1");

        assertFalse(page.items().stream().anyMatch(item -> hidden.equals(item.postId())));
        assertEquals(2, page.items().size());
        // L'exclusion est demandée à la requête, qui est la seule à connaître
        // le porteur : l'ancien chemin sans porteur n'est plus emprunté.
        assertTrue(projection.viewerAwareCalls > 0);
        assertEquals(0, projection.viewerBlindCalls);
    }

    @Test
    void anExcludedPostAlsoLeavesTheFollowingAudience() {
        ExclusionProjection projection = new ExclusionProjection();
        UUID hidden = projection.posts.getFirst().post().postId();
        projection.excluded.put("viewer-1", Set.of(hidden));
        FeedQueryService service = new FeedQueryService(projection, new CounterCache(),
                new PersonalizedRankingStrategy(), noAds(), new FeedMixProperties(),
                (viewer, bearer, correlation) -> List.of("author-0", "author-1", "author-2"));

        FeedPage page = service.feed("viewer-1", 0, 20, FeedAudience.FOLLOWING, null, "corr-1");

        assertFalse(page.items().stream().anyMatch(item -> hidden.equals(item.postId())));
        assertEquals(2, page.items().size());
    }

    @Test
    void aViewerWhoExcludedNothingSeesEverything() {
        ExclusionProjection projection = new ExclusionProjection();
        assertEquals(3, service(projection).feed("viewer-9", 0, 20, "corr-1").items().size());
    }

    /**
     * Une publication supprimée disparaît par la projection, non par l'avis :
     * {@code content.post.deleted} la rend indisponible, et toutes les requêtes
     * de candidats filtrent déjà sur {@code available}.
     */
    @Test
    void aDeletedPostIsNoLongerAvailableForAnyAudience() {
        Instant now = Instant.now();
        UUID post = UUID.randomUUID();
        FeedPost published = new FeedPost(post, "author-0", "texte", "PUBLIC", "PUBLISHED", null, List.of(), List.of(),
                now, now);
        FeedPost deleted = new FeedPost(post, "author-0", "texte", "PUBLIC", "DELETED", null, List.of(), List.of(),
                now, now);

        assertTrue(published.available());
        assertFalse(deleted.available());
    }

    // ---- la légende corrigée ---------------------------------------------

    @Test
    void aCorrectedCaptionTravelsAsFarAsTheFeedItem() {
        Instant edited = Instant.parse("2026-11-16T14:48:24Z");
        ExclusionProjection projection = new ExclusionProjection(edited);

        FeedPage page = service(projection).feed("viewer-9", 0, 20, "corr-1");

        // C'est ce champ qui fait apparaître « Modifié » sur la carte, sans un
        // second appel à content-service.
        assertTrue(page.items().stream().allMatch(item -> edited.equals(item.editedAt())));
    }

    @Test
    void anUntouchedCaptionCarriesNoEditMark() {
        FeedPage page = service(new ExclusionProjection()).feed("viewer-9", 0, 20, "corr-1");
        assertTrue(page.items().stream().allMatch(item -> item.editedAt() == null));
    }

    // ---- outillage -------------------------------------------------------

    private FeedQueryService service(FeedProjectionPort projection) {
        return new FeedQueryService(projection, new CounterCache(), new PersonalizedRankingStrategy(), noAds(),
                new FeedMixProperties());
    }

    /** Le vrai service, drapeau ferme : il rend la liste organique telle quelle. */
    private AdInjectionService noAds() {
        return new AdInjectionService(null, false, 3, 8);
    }

    /** Projection qui sait exclure, et qui dit par quel chemin on l'appelle. */
    private static class ExclusionProjection implements FeedProjectionPort {
        final List<FeedCandidate> posts = new ArrayList<>();
        final Map<String, Set<UUID>> excluded = new HashMap<>();
        int viewerAwareCalls;
        int viewerBlindCalls;

        ExclusionProjection() {
            this(null);
        }

        ExclusionProjection(Instant editedAt) {
            Instant now = Instant.parse("2026-11-16T12:00:00Z");
            for (int index = 0; index < 3; index++) {
                FeedPost post = new FeedPost(UUID.randomUUID(), "author-" + index, "texte-" + index, "PUBLIC",
                        "PUBLISHED", null, "NONE", null, List.of(), List.of(), null, null, now.minusSeconds(index),
                        now, editedAt);
                posts.add(new FeedCandidate(post, FeedMetric.empty(post.postId())));
            }
        }

        public void savePost(FeedPost post) {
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
        }

        public List<FeedCandidate> candidates(int limit) {
            viewerBlindCalls++;
            return posts;
        }

        public List<FeedCandidate> candidatesByAuthors(Set<String> authorIds, int limit) {
            viewerBlindCalls++;
            return posts;
        }

        public List<FeedCandidate> candidatesForViewer(String viewerId, int limit) {
            viewerAwareCalls++;
            return visibleTo(viewerId);
        }

        public List<FeedCandidate> candidatesByAuthorsForViewer(Set<String> authorIds, String viewerId, int limit) {
            viewerAwareCalls++;
            return visibleTo(viewerId).stream()
                    .filter(candidate -> authorIds.contains(candidate.post().authorId()))
                    .toList();
        }

        public Map<String, Double> authorAffinities(String user) {
            return Map.of();
        }

        private List<FeedCandidate> visibleTo(String viewerId) {
            Set<UUID> hidden = excluded.getOrDefault(viewerId, Set.of());
            return posts.stream().filter(candidate -> !hidden.contains(candidate.post().postId())).toList();
        }
    }

    /** Projection qui retient simplement ce qu'on lui écrit. */
    private static class MemoryProjection implements FeedProjectionPort {
        final Map<String, PostFeedbackSignal> feedback = new HashMap<>();
        final Map<String, Double> signals = new HashMap<>();

        public void savePost(FeedPost post) {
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
        public void recordFeedback(String viewerId, UUID postId, PostFeedbackSignal signal) {
            feedback.put(viewerId + ":" + postId, signal);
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
