package com.yeyamo_mobile.api.interaction_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.interaction_service.application.port.InteractionCachePort;
import com.yeyamo_mobile.api.interaction_service.application.port.InteractionOutboxPort;
import com.yeyamo_mobile.api.interaction_service.domain.model.AuthorLifecycleState;
import com.yeyamo_mobile.api.interaction_service.domain.model.RelationType;
import com.yeyamo_mobile.api.interaction_service.domain.port.AuthorLifecycleRepository;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.RelationEntity;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.SpringCheckInRepository;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.SpringCommentRepository;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.SpringRelationRepository;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.SpringShareRepository;

/**
 * Les trois transitions de la suppression de compte, côté interactions.
 *
 * <p>Le point le moins évident, et donc le plus testé : à l'effacement,
 * {@code masked} repasse à <strong>faux</strong>. Les commentaires et les avis
 * sont conservés et doivent réapparaître signés « Compte supprimé », alors que
 * pendant le délai de grâce ils étaient cachés.</p>
 */
class AccountLifecycleServiceTests {

    private static final String AUTHOR = "author-42";
    private static final Instant NOW = Instant.parse("2026-11-17T10:00:00Z");

    private static Instant later(int minutes) {
        return NOW.plusSeconds(minutes * 60L);
    }

    private final Map<String, AuthorLifecycleState> states = new HashMap<>();
    private final List<String> events = new ArrayList<>();
    private final List<UUID> evicted = new ArrayList<>();

    private AuthorLifecycleRepository lifecycles;
    private SpringRelationRepository relations;
    private SpringShareRepository shares;
    private SpringCheckInRepository checkIns;
    private SpringCommentRepository comments;
    private AccountLifecycleService service;

    @BeforeEach
    void setup() {
        states.clear();
        events.clear();
        evicted.clear();

        lifecycles = mock(AuthorLifecycleRepository.class);
        relations = mock(SpringRelationRepository.class);
        shares = mock(SpringShareRepository.class);
        checkIns = mock(SpringCheckInRepository.class);
        comments = mock(SpringCommentRepository.class);

        when(lifecycles.state(anyString()))
                .thenAnswer(call -> states.getOrDefault(call.getArgument(0), AuthorLifecycleState.UNKNOWN));
        org.mockito.Mockito.doAnswer(call -> {
            states.put(call.getArgument(0), new AuthorLifecycleState(
                    call.getArgument(1), call.getArgument(2), call.getArgument(3)));
            return null;
        }).when(lifecycles).save(anyString(), org.mockito.ArgumentMatchers.anyBoolean(),
                org.mockito.ArgumentMatchers.anyBoolean(), any());

        when(relations.findByUserId(anyString())).thenReturn(List.of());
        when(comments.findPostIdsCommentedBy(anyString())).thenReturn(List.of());
        when(shares.findPostIdsSharedBy(anyString())).thenReturn(List.of());
        when(checkIns.findByUserIdOrderByOccurredAtDesc(anyString(), any())).thenReturn(List.of());

        InteractionOutboxPort outbox = (eventType, aggregateType, aggregateId, actorId, correlationId, payload) ->
                events.add(eventType + ":" + aggregateId);
        InteractionCachePort cache = new InteractionCachePort() {
            public java.util.Optional<InteractionSummary.Counts> getCounts(UUID postId) {
                return java.util.Optional.empty();
            }

            public void putCounts(UUID postId, InteractionSummary.Counts counts) {
            }

            public void evict(UUID postId) {
                evicted.add(postId);
            }
        };

        service = new AccountLifecycleService(lifecycles, relations, shares, checkIns, comments, outbox, cache);
    }

    // ---- masquage ---------------------------------------------------------

    @Test
    void maskingHidesTheCommentsWithoutDestroyingThem() {
        UUID post = UUID.randomUUID();
        when(comments.findPostIdsCommentedBy(AUTHOR)).thenReturn(List.of(post));

        assertTrue(service.mask(AUTHOR, NOW));

        assertTrue(states.get(AUTHOR).masked());
        assertFalse(states.get(AUTHOR).erased());
        // Le compteur mis en cache incluait ses commentaires.
        assertEquals(List.of(post), evicted);
        // Rien n'est supprimé.
        verify(relations, never()).delete(any());
        verify(comments, never()).deleteCommentLikesOf(anyString());
        assertTrue(events.isEmpty());
    }

    @Test
    void cancellingBringsTheCommentsBack() {
        service.mask(AUTHOR, NOW);

        assertTrue(service.unmask(AUTHOR, later(5)));

        assertFalse(states.get(AUTHOR).masked());
    }

    @Test
    void aBlankIdentifierIsRefusedWithoutTouchingAnything() {
        assertFalse(service.mask(null, NOW));
        assertFalse(service.mask("   ", NOW));
        assertTrue(states.isEmpty());
    }

    // ---- ordre des événements ---------------------------------------------

    @Test
    void aLateDeletionRequestNeverRehidesAReactivatedAccount() {
        service.mask(AUTHOR, NOW);
        service.unmask(AUTHOR, later(5));

        assertFalse(service.mask(AUTHOR, NOW));

        assertFalse(states.get(AUTHOR).masked());
    }

    @Test
    void aLateCancellationNeverUnhidesAFreshlyMaskedAccount() {
        service.mask(AUTHOR, later(5));

        assertFalse(service.unmask(AUTHOR, NOW));

        assertTrue(states.get(AUTHOR).masked());
    }

    @Test
    void erasureIsAbsorbing() {
        service.erase(AUTHOR, null, later(2));

        assertFalse(service.mask(AUTHOR, later(99)));
        assertTrue(states.get(AUTHOR).erased());
        assertFalse(states.get(AUTHOR).masked());
    }

    // ---- effacement -------------------------------------------------------

    @Test
    void erasureUnmasksSoCommentsComeBackSignedAsADeletedAccount() {
        service.mask(AUTHOR, NOW);
        assertTrue(states.get(AUTHOR).masked());

        service.erase(AUTHOR, null, later(2));

        // C'est le point le moins évident : les commentaires et les avis sont
        // conservés, donc ils doivent redevenir visibles une fois le compte
        // effacé. C'est user-service qui fournit alors « Compte supprimé ».
        assertFalse(states.get(AUTHOR).masked());
        assertTrue(states.get(AUTHOR).erased());
    }

    @Test
    void everyLikeAndFavouriteIsRemovedAndAnnounced() {
        UUID likedPost = UUID.randomUUID();
        UUID savedPost = UUID.randomUUID();
        when(relations.findByUserId(AUTHOR)).thenReturn(List.of(
                relation(likedPost, RelationType.LIKE), relation(savedPost, RelationType.FAVORITE)));

        assertEquals(2, service.erase(AUTHOR, "corr-1", later(2)));

        // Les compteurs de ce service sont calculés à la demande : supprimer
        // les lignes suffit. Mais feed-service garde une copie dans
        // feed_metrics, et il décrémente sur ces événements exacts.
        assertEquals(List.of("interaction.like.removed:" + likedPost,
                "interaction.favorite.removed:" + savedPost), events);
        verify(relations, org.mockito.Mockito.times(2)).delete(any(RelationEntity.class));
        assertTrue(evicted.contains(likedPost));
        assertTrue(evicted.contains(savedPost));
    }

    @Test
    void erasureAlsoRemovesSharesCommentLikesAndCheckIns() {
        when(comments.deleteCommentLikesOf(AUTHOR)).thenReturn(3);
        when(shares.deleteByUserId(AUTHOR)).thenReturn(2);

        service.erase(AUTHOR, null, later(2));

        verify(comments).deleteCommentLikesOf(AUTHOR);
        verify(shares).deleteByUserId(AUTHOR);
        verify(checkIns).findByUserIdOrderByOccurredAtDesc(eq(AUTHOR), any());
    }

    @Test
    void erasureNeverDeletesTheCommentsThemselves() {
        service.erase(AUTHOR, null, later(2));

        // Les commentaires et les avis sont conservés : seule leur signature
        // change, et elle vient de user-service.
        verify(comments, never()).deleteAll();
        verify(comments, never()).deleteById(any());
    }

    @Test
    void replayingTheErasureEmitsNothingMore() {
        when(relations.findByUserId(AUTHOR)).thenReturn(List.of(relation(UUID.randomUUID(), RelationType.LIKE)));
        service.erase(AUTHOR, null, later(2));
        events.clear();

        assertEquals(0, service.erase(AUTHOR, null, later(2)));
        assertTrue(events.isEmpty());
    }

    @Test
    void theCacheOfEveryTouchedPostIsDropped() {
        UUID commented = UUID.randomUUID();
        UUID shared = UUID.randomUUID();
        when(comments.findPostIdsCommentedBy(AUTHOR)).thenReturn(List.of(commented));
        when(shares.findPostIdsSharedBy(AUTHOR)).thenReturn(List.of(shared));

        service.erase(AUTHOR, null, later(2));

        assertTrue(evicted.containsAll(List.of(commented, shared)));
    }

    // ---- outillage --------------------------------------------------------

    private RelationEntity relation(UUID postId, RelationType type) {
        RelationEntity entity = new RelationEntity();
        entity.setId(UUID.randomUUID());
        entity.setPostId(postId);
        entity.setUserId(AUTHOR);
        entity.setType(type);
        entity.setCreatedAt(Instant.now());
        return entity;
    }

}
