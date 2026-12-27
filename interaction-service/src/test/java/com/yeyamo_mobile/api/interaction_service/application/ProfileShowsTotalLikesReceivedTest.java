package com.yeyamo_mobile.api.interaction_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.interaction_service.application.port.LikesReceivedCachePort;
import com.yeyamo_mobile.api.interaction_service.domain.model.PostRelation;
import com.yeyamo_mobile.api.interaction_service.domain.model.RelationType;
import com.yeyamo_mobile.api.interaction_service.domain.port.RelationRepository;
import com.yeyamo_mobile.api.interaction_service.infrastructure.client.AuthorPostsClient;

/**
 * P4 - Le profil affiche le total des « j'aime » RECUS.
 *
 * <p><strong>Ce qu'il affichait.</strong> « Abonnements · Abonnés · Publications ».
 * Et « Publications » ne venait meme pas du serveur :
 * {@code profile.api.ts:272} pose {@code publications_count: 0} et l'ecran
 * recalcule la taille de la page deja chargee. Un nombre de publications ne dit
 * rien de ce qu'un compte apporte.</p>
 *
 * <p><strong>Pourquoi le total vit ici.</strong> Les j'aime sont dans
 * {@code interaction_relations} (type {@code LIKE}, migration V1), mais cette
 * table ne porte que {@code post_id} : elle ne sait pas QUI a publie. L'auteur vit
 * chez content-service. Le total est donc la jointure des deux, en UNE requete
 * agregee -- jamais un compte par publication.</p>
 */
class ProfileShowsTotalLikesReceivedTest {

    private static final String AUTHOR = "auth-5";
    private static final UUID POST_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID POST_B = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID SOMEONE_ELSE = UUID.fromString("33333333-3333-4333-8333-333333333333");

    private final MemoryRelations relations = new MemoryRelations();
    private final AuthorPostsClient posts = mock(AuthorPostsClient.class);
    private final MemoryCache cache = new MemoryCache();
    private final LikesReceivedService service = new LikesReceivedService(relations, posts, cache);

    @Test
    @DisplayName("le total ne compte que les j'aime des publications du compte")
    void thetotalCountsOnlyTheLikesOfTheAccountsPosts() {
        relations.like(POST_A, "liker-1");
        relations.like(POST_A, "liker-2");
        relations.like(POST_B, "liker-1");
        relations.like(SOMEONE_ELSE, "liker-1");
        when(posts.publishedPostIdsOf(AUTHOR)).thenReturn(List.of(POST_A, POST_B));

        assertEquals(3, service.likesReceivedBy(AUTHOR),
                "le j'aime pose sur la publication d'un autre compte ne compte pas");
    }

    /** Les favoris ne sont pas des j'aime : la meme table porte les deux. */
    @Test
    @DisplayName("un favori n'est pas un j'aime")
    void afavouriteIsNotALike() {
        relations.like(POST_A, "liker-1");
        relations.favourite(POST_A, "liker-2");
        when(posts.publishedPostIdsOf(AUTHOR)).thenReturn(List.of(POST_A));

        assertEquals(1, service.likesReceivedBy(AUTHOR));
    }

    /** Une seule requete agregee, quel que soit le nombre de publications. */
    @Test
    @DisplayName("un seul comptage, pas un par publication")
    void onesingleCountQueryWhateverTheNumberOfPosts() {
        List<UUID> many = new ArrayList<>();
        for (int index = 0; index < 120; index++) {
            UUID postId = UUID.randomUUID();
            many.add(postId);
            relations.like(postId, "liker-" + index);
        }
        when(posts.publishedPostIdsOf(AUTHOR)).thenReturn(many);

        assertEquals(120, service.likesReceivedBy(AUTHOR));
        assertEquals(1, relations.batchCalls, "cent vingt publications, un seul comptage");
        assertEquals(0, relations.singleCalls, "aucun comptage par publication");
    }

    @Test
    @DisplayName("sans publication, le total vaut zero et n'est pas mis en cache")
    void withoutAnyPostTheTotalIsZeroAndIsNotCached() {
        when(posts.publishedPostIdsOf(AUTHOR)).thenReturn(List.of());

        assertEquals(0, service.likesReceivedBy(AUTHOR));
        assertTrue(cache.stored.isEmpty(),
                "content-service peut n'avoir pas repondu : un zero fige serait pire qu'un zero provisoire");
    }

    @Test
    @DisplayName("le total est mis en cache, puis relu sans recalcul")
    void thetotalIsCachedThenReadWithoutRecomputing() {
        relations.like(POST_A, "liker-1");
        when(posts.publishedPostIdsOf(AUTHOR)).thenReturn(List.of(POST_A));

        assertEquals(1, service.likesReceivedBy(AUTHOR));
        assertEquals(1, service.likesReceivedBy(AUTHOR));

        assertEquals(1, relations.batchCalls, "le second appel vient du cache");
        verify(posts, times(1)).publishedPostIdsOf(AUTHOR);
    }

    @Test
    @DisplayName("un j'aime pose ou retire efface le total de l'AUTEUR")
    void alikeAddedOrRemovedEvictsTheAuthorsTotal() {
        relations.like(POST_A, "liker-1");
        when(posts.publishedPostIdsOf(AUTHOR)).thenReturn(List.of(POST_A));
        service.likesReceivedBy(AUTHOR);
        assertEquals(1, cache.stored.size());

        service.invalidate(AUTHOR);

        assertTrue(cache.stored.isEmpty(), "le total doit etre recalcule au prochain affichage");
    }

    /** Un identifiant vide ne declenche aucune requete. */
    @Test
    @DisplayName("un compte sans identifiant ne declenche rien")
    void anaccountWithoutAnIdentifierTriggersNothing() {
        assertEquals(0, service.likesReceivedBy(null));
        assertEquals(0, service.likesReceivedBy("   "));

        verify(posts, never()).publishedPostIdsOf(anyString());
        assertEquals(0, relations.batchCalls);
    }

    /** L'invalidation d'un auteur inconnu ne casse rien. */
    @Test
    @DisplayName("invalider un auteur absent ne casse rien")
    void invalidatingAnAbsentAuthorBreaksNothing() {
        service.invalidate(null);
        service.invalidate("");

        assertTrue(cache.stored.isEmpty());
        verify(posts, never()).ownerOf(any());
    }

    // ---- doublures ------------------------------------------------------

    /** Le depot, en memoire, qui COMPTE ses appels : c'est l'objet du test N+1. */
    private static final class MemoryRelations implements RelationRepository {
        final List<PostRelation> values = new ArrayList<>();
        int batchCalls;
        int singleCalls;

        void like(UUID postId, String userId) { values.add(PostRelation.create(postId, userId, RelationType.LIKE)); }
        void favourite(UUID postId, String userId) { values.add(PostRelation.create(postId, userId, RelationType.FAVORITE)); }

        @Override public Optional<PostRelation> find(UUID postId, String userId, RelationType type) {
            return values.stream()
                    .filter(value -> value.postId().equals(postId) && value.userId().equals(userId) && value.type() == type)
                    .findFirst();
        }
        @Override public PostRelation save(PostRelation relation) { values.add(relation); return relation; }
        @Override public void delete(PostRelation relation) { values.remove(relation); }
        @Override public long count(UUID postId, RelationType type) {
            singleCalls++;
            return values.stream().filter(value -> value.postId().equals(postId) && value.type() == type).count();
        }
        @Override public long countOnPosts(Collection<UUID> postIds, RelationType type) {
            batchCalls++;
            return values.stream().filter(value -> postIds.contains(value.postId()) && value.type() == type).count();
        }
        @Override public List<PostRelation> findFavorites(String userId, int limit) { return List.of(); }
        @Override public List<PostRelation> findLikes(String userId, int limit) { return List.of(); }
    }

    /** Le cache, FIDELE : ce qu'on y ecrit se relit, et l'effacer le retire. */
    private static final class MemoryCache implements LikesReceivedCachePort {
        final Map<String, Long> stored = new HashMap<>();

        @Override public Optional<Long> get(String authorId) { return Optional.ofNullable(stored.get(authorId)); }
        @Override public void put(String authorId, long total) { stored.put(authorId, total); }
        @Override public void evict(String authorId) { stored.remove(authorId); }
    }
}
