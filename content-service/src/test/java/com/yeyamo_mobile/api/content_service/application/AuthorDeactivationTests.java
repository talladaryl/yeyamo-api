package com.yeyamo_mobile.api.content_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.content_service.domain.model.Post;
import com.yeyamo_mobile.api.content_service.domain.model.PostStatus;
import com.yeyamo_mobile.api.content_service.domain.model.PostVisibility;
import com.yeyamo_mobile.api.content_service.domain.port.AuthorLifecycleState;
import com.yeyamo_mobile.api.content_service.domain.port.DeactivatedAuthorRepository;
import com.yeyamo_mobile.api.content_service.domain.port.PostRepository;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;

/**
 * Le masquage par auteur, et l'effacement.
 *
 * <p>Le cas qui justifie tout le dispositif est
 * {@link #aPostCreatedAfterTheDeactivationIsHiddenToo()} : un jeton d'accès
 * reste valide jusqu'à trente minutes après la désactivation
 * ({@code jwt.access-token-expiration}), donc l'auteur peut encore publier
 * après l'événement. Marquer les publications une à une laisserait passer
 * celles-là.</p>
 */
class AuthorDeactivationTests {

    private static final String AUTHOR = "author";
    private static final String OTHER_AUTHOR = "someone-else";
    /** L'instant de référence des événements de ces tests. */
    private static final Instant NOW = Instant.parse("2026-11-17T10:00:00Z");

    private static Instant later(int minutes) {
        return NOW.plusSeconds(minutes * 60L);
    }

    private final List<String> events = new ArrayList<>();
    private final MemoryDeactivatedAuthors deactivated = new MemoryDeactivatedAuthors();
    private final MemoryPosts repository = new MemoryPosts(deactivated);
    private PostApplicationService service;

    @BeforeEach
    void setup() {
        events.clear();
        service = new PostApplicationService(repository, new ContentOutboxPort() {
            public void append(String eventType, Post post, String correlationId, String actorId) {
                events.add(eventType + ":" + post.getId());
            }

            public void append(String eventType, String aggregate, String actor, String correlation,
                    Map<String, String> payload) {
            }
        }, (type, id) -> {
        });
        service.setDeactivatedAuthors(deactivated);
    }

    // ---- masquage ---------------------------------------------------------

    @Test
    void aPostOfADeactivatedAuthorIsNoLongerReadable() {
        Post post = published(AUTHOR, "Bonjour");

        service.maskAuthor(AUTHOR, NOW);

        assertEquals("POST_NOT_FOUND",
                assertThrows(ContentException.class, () -> service.publicPost(post.getId())).getCode());
    }

    @Test
    void aPostCreatedAfterTheDeactivationIsHiddenToo() {
        service.maskAuthor(AUTHOR, NOW);

        // Le jeton d'accès de l'auteur est encore valide : il publie après coup.
        Post late = published(AUTHOR, "Publié après la désactivation");

        // Et cette publication est invisible elle aussi, parce que c'est
        // l'auteur qui est marqué, pas la publication.
        assertEquals("POST_NOT_FOUND",
                assertThrows(ContentException.class, () -> service.publicPost(late.getId())).getCode());
        assertTrue(service.publicPostsByAuthor(AUTHOR, 50).isEmpty());
        assertTrue(service.publicPostsByIds(List.of(late.getId())).isEmpty());
    }

    @Test
    void anotherAuthorIsUntouched() {
        Post mine = published(AUTHOR, "A masquer");
        Post theirs = published(OTHER_AUTHOR, "Visible");

        service.maskAuthor(AUTHOR, NOW);

        assertEquals(theirs.getId(), service.publicPost(theirs.getId()).getId());
        assertEquals(List.of(theirs.getId()),
                service.publicPostsByIds(List.of(mine.getId(), theirs.getId())).stream().map(Post::getId).toList());
    }

    @Test
    void theAuthorStillSeesTheirOwnPostsDuringTheGracePeriod() {
        Post post = published(AUTHOR, "Toujours la");

        service.maskAuthor(AUTHOR, NOW);

        // C'est ce qui rend la réactivation compréhensible : la personne voit
        // que rien n'a été détruit.
        assertEquals(List.of(post.getId()), service.myPosts(AUTHOR, 50).stream().map(Post::getId).toList());
        assertEquals(post.getId(), service.myPost(post.getId(), AUTHOR, false).getId());
    }

    @Test
    void cancellingRestoresEveryPostExactlyAsItWas() {
        Post before = published(AUTHOR, "Avant");
        service.maskAuthor(AUTHOR, NOW);
        Post during = published(AUTHOR, "Pendant");

        service.unmaskAuthor(AUTHOR, later(1));

        assertEquals(before.getId(), service.publicPost(before.getId()).getId());
        assertEquals(during.getId(), service.publicPost(during.getId()).getId());
        assertEquals(2, service.publicPostsByAuthor(AUTHOR, 50).size());
    }

    @Test
    void maskingTwiceChangesNothing() {
        Post post = published(AUTHOR, "Bonjour");

        service.maskAuthor(AUTHOR, NOW);
        service.maskAuthor(AUTHOR, NOW);

        assertTrue(deactivated.isDeactivated(AUTHOR));
        assertEquals(1, deactivated.states.size());

        service.unmaskAuthor(AUTHOR, later(1));
        // Et démasquer deux fois ne lève rien.
        service.unmaskAuthor(AUTHOR, later(1));
        assertFalse(deactivated.isDeactivated(AUTHOR));
        assertEquals(post.getId(), service.publicPost(post.getId()).getId());
    }

    // ---- ordre des événements ---------------------------------------------

    @Test
    void aLateDeletionRequestNeverRemasksAReactivatedAccount() {
        Post post = published(AUTHOR, "Bonjour");
        service.maskAuthor(AUTHOR, NOW);
        service.unmaskAuthor(AUTHOR, later(5));

        // Le user.deletion_requested revient, en retard. Il est antérieur au
        // user.deletion_cancelled déjà appliqué : il ne doit plus rien masquer,
        // sinon le contenu resterait invisible alors que le compte est actif.
        assertFalse(service.maskAuthor(AUTHOR, NOW));

        assertFalse(deactivated.isDeactivated(AUTHOR));
        assertEquals(post.getId(), service.publicPost(post.getId()).getId());
    }

    @Test
    void aNewerRequestIsStillApplied() {
        Post post = published(AUTHOR, "Bonjour");
        service.maskAuthor(AUTHOR, NOW);
        service.unmaskAuthor(AUTHOR, later(5));

        assertTrue(service.maskAuthor(AUTHOR, later(10)));

        assertEquals("POST_NOT_FOUND",
                assertThrows(ContentException.class, () -> service.publicPost(post.getId())).getCode());
    }

    @Test
    void aLateCancellationNeverUnmasksAFreshlyMaskedAccount() {
        Post post = published(AUTHOR, "Bonjour");
        service.maskAuthor(AUTHOR, later(5));

        assertFalse(service.unmaskAuthor(AUTHOR, NOW));

        assertTrue(deactivated.isDeactivated(AUTHOR));
        assertEquals("POST_NOT_FOUND",
                assertThrows(ContentException.class, () -> service.publicPost(post.getId())).getCode());
    }

    @Test
    void erasureIsAbsorbingEvenAgainstALaterCancellation() {
        published(AUTHOR, "Bonjour");
        service.eraseAuthorContent(AUTHOR, null, later(2));

        // Même postérieure, aucune annulation ne redonne de la visibilité.
        assertFalse(service.unmaskAuthor(AUTHOR, later(99)));
        assertTrue(deactivated.isDeactivated(AUTHOR));
        assertTrue(service.publicPostsByAuthor(AUTHOR, 50).isEmpty());
    }

    @Test
    void anEventWithoutADateKeepsTheOldBehaviour() {
        Post post = published(AUTHOR, "Bonjour");

        // Un producteur qui n'envoie pas occurredAt : le plus récent gagne.
        assertTrue(service.maskAuthor(AUTHOR, null));
        assertTrue(deactivated.isDeactivated(AUTHOR));
        assertTrue(service.unmaskAuthor(AUTHOR, null));
        assertEquals(post.getId(), service.publicPost(post.getId()).getId());
    }

    // ---- injection ---------------------------------------------------------

    @Test
    void aMissingRepositoryFailsLoudlyInsteadOfDisablingTheFilter() {
        PostApplicationService unwired = new PostApplicationService(
                new MemoryPosts(new MemoryDeactivatedAuthors()), new ContentOutboxPort() {
                    public void append(String eventType, Post post, String correlationId, String actorId) {
                    }

                    public void append(String eventType, String aggregate, String actor, String correlation,
                            Map<String, String> payload) {
                    }
                }, (type, id) -> {
                });

        // Jamais de repli silencieux : sans le dépôt, le filtrage par auteur
        // serait désactivé et le contenu d'un compte en attente de suppression
        // resterait visible de tous.
        NullPointerException failure = assertThrows(NullPointerException.class,
                () -> unwired.maskAuthor(AUTHOR, NOW));
        assertTrue(failure.getMessage().contains("DeactivatedAuthorRepository"), failure.getMessage());
    }

    // ---- effacement -------------------------------------------------------

    @Test
    void erasureSoftDeletesEveryPostAndEmitsOneEventEach() {
        Post first = published(AUTHOR, "Une");
        Post second = published(AUTHOR, "Deux");
        Post theirs = published(OTHER_AUTHOR, "Pas touche");
        events.clear();

        assertEquals(2, service.eraseAuthorContent(AUTHOR, "corr-1", later(2)));

        // Le même événement que la suppression manuelle de X3 : les projections
        // en aval se mettent à jour par le chemin qu'elles connaissent déjà.
        assertEquals(Set.of("content.post.deleted:" + first.getId(), "content.post.deleted:" + second.getId()),
                new HashSet<>(events));
        assertEquals(PostStatus.DELETED, repository.data.get(first.getId()).getStatus());
        assertEquals(PostStatus.DELETED, repository.data.get(second.getId()).getStatus());
        assertEquals(PostStatus.PUBLISHED, repository.data.get(theirs.getId()).getStatus());
    }

    @Test
    void erasureAlsoCoversDraftsAndArchivedPosts() {
        Post draft = service.createDraft(AUTHOR,
                new PostCommand("Brouillon", PostVisibility.PUBLIC, null, List.of(), Set.of()), null);
        Post live = published(AUTHOR, "Publiee");
        service.archive(live.getId(), AUTHOR, false, null);
        events.clear();

        assertEquals(2, service.eraseAuthorContent(AUTHOR, null, later(2)));

        assertEquals(PostStatus.DELETED, repository.data.get(draft.getId()).getStatus());
        assertEquals(PostStatus.DELETED, repository.data.get(live.getId()).getStatus());
    }

    @Test
    void replayingTheErasureEmitsNothingMore() {
        published(AUTHOR, "Une");
        published(AUTHOR, "Deux");

        assertEquals(2, service.eraseAuthorContent(AUTHOR, null, later(2)));
        events.clear();

        // Kafka peut redélivrer user.deleted : rien ne doit bouger.
        assertEquals(0, service.eraseAuthorContent(AUTHOR, null, later(2)));
        assertTrue(events.isEmpty());
    }

    @Test
    void erasureKeepsTheAuthorMaskedSoNothingReappears() {
        published(AUTHOR, "Une");

        service.eraseAuthorContent(AUTHOR, null, later(2));

        // Un user.deletion_cancelled arrivé en retard ne doit pas rendre
        // visibles des publications déjà supprimées : elles le restent par leur
        // statut, et l'auteur reste marqué en plus.
        assertTrue(deactivated.isDeactivated(AUTHOR));
        service.unmaskAuthor(AUTHOR, later(1));
        assertTrue(service.publicPostsByAuthor(AUTHOR, 50).isEmpty());
    }

    @Test
    void erasingAnAuthorWithoutPostsIsHarmless() {
        assertEquals(0, service.eraseAuthorContent(AUTHOR, null, later(2)));
        assertEquals(0, service.eraseAuthorContent(null, null, NOW));
        assertEquals(0, service.eraseAuthorContent("   ", null, NOW));
        assertTrue(events.isEmpty());
    }

    // ---- outillage --------------------------------------------------------

    private Post published(String authorId, String caption) {
        Post post = service.createDraft(authorId,
                new PostCommand(caption, PostVisibility.PUBLIC, null, List.of(), Set.of()), null);
        return service.publish(post.getId(), authorId, false, null);
    }

    /** Le port du cycle de vie des auteurs, en mémoire. */
    private static class MemoryDeactivatedAuthors implements DeactivatedAuthorRepository {
        final Map<String, AuthorLifecycleState> states = new LinkedHashMap<>();

        public AuthorLifecycleState state(String authorId) {
            if (authorId == null || authorId.isBlank()) return AuthorLifecycleState.UNKNOWN;
            return states.getOrDefault(authorId, AuthorLifecycleState.UNKNOWN);
        }

        public void save(String authorId, boolean masked, boolean erased, Instant lastEventAt) {
            states.put(authorId, new AuthorLifecycleState(masked, erased, lastEventAt));
        }

        public boolean isDeactivated(String authorId) {
            return state(authorId).masked();
        }
    }

    /**
     * Le dépôt des publications, en mémoire.
     *
     * <p>Les lectures publiques y reproduisent le {@code NOT EXISTS} que porte
     * le JPQL de {@code SpringPostRepository}, et les lectures privées ne
     * filtrent rien : ces tests portent donc sur le comportement attendu, pas
     * sur l'implémentation JPA. L'exclusion réelle en base est verifiée par le
     * démarrage du contexte, qui valide chaque requête.</p>
     */
    private record MemoryPosts(MemoryDeactivatedAuthors deactivated, Map<UUID, Post> data)
            implements PostRepository {

        MemoryPosts(MemoryDeactivatedAuthors deactivated) {
            this(deactivated, new LinkedHashMap<>());
        }

        /** P4. Les identifiants des publications PUBLIEES de cet auteur. */
        public List<UUID> findPublishedIdsByAuthor(String authorId) {
            return data.values().stream()
                    .filter(post -> post.getAuthorId().equals(authorId)
                            && post.getStatus() == com.yeyamo_mobile.api.content_service.domain.model.PostStatus.PUBLISHED)
                    .map(Post::getId)
                    .toList();
        }

        /** C6c P3. Les epingles de cet auteur, comme le fait la requete SQL. */
        public long countPinnedByAuthor(String authorId) {
            return data.values().stream().filter(post -> post.getAuthorId().equals(authorId) && post.pinned()).count();
        }

        public Post save(Post post) {
            data.put(post.getId(), post);
            return post;
        }

        public Optional<Post> findById(UUID id) {
            return Optional.ofNullable(data.get(id));
        }

        /** Lecture privée : aucun filtre, l'auteur voit ses propres publications. */
        public List<Post> findByAuthor(String authorId, int limit) {
            return data.values().stream()
                    .filter(post -> post.getAuthorId().equals(authorId))
                    .filter(post -> post.getStatus() != PostStatus.DELETED)
                    .limit(limit)
                    .toList();
        }

        public List<Post> findAllByAuthor(String authorId) {
            return data.values().stream().filter(post -> post.getAuthorId().equals(authorId)).toList();
        }

        public List<Post> findPublishedByIds(List<UUID> ids) {
            return ids.stream().map(data::get).filter(Objects::nonNull).filter(this::visible).toList();
        }

        /*
         * G3 R55. Le port compte desormais les publications d'un auteur : le
         * double en memoire compte ce qu'il a, sans plafond de page.
         */
        public long countPublishedByAuthor(String authorId) {
            return findPublishedByAuthor(authorId, Integer.MAX_VALUE).size();
        }

        public List<Post> findPublishedByAuthor(String authorId, int limit) {
            return data.values().stream()
                    .filter(post -> post.getAuthorId().equals(authorId))
                    .filter(this::visible)
                    .limit(limit)
                    .toList();
        }

        public List<Post> findPublishedByHashtag(String hashtag, int limit) {
            return data.values().stream()
                    .filter(post -> post.getHashtags().contains(hashtag))
                    .filter(this::visible)
                    .toList();
        }

        public List<Post> findPublishedByCatalogAsset(UUID assetId, int limit) {
            return data.values().stream()
                    .filter(post -> assetId.equals(post.getCatalogAssetId()))
                    .filter(this::visible)
                    .toList();
        }

        private boolean visible(Post post) {
            return post.publiclyVisible() && !deactivated.isDeactivated(post.getAuthorId());
        }
    }
}
