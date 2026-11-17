package com.yeyamo_mobile.api.content_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.content_service.domain.model.Post;
import com.yeyamo_mobile.api.content_service.domain.model.PostStatus;
import com.yeyamo_mobile.api.content_service.domain.model.PostVisibility;
import com.yeyamo_mobile.api.content_service.domain.port.DeactivatedAuthorRepository;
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

    private final List<String> events = new ArrayList<>();
    private final PostApplicationServiceTests.MemoryPosts repository = new PostApplicationServiceTests.MemoryPosts();
    private final MemoryDeactivatedAuthors deactivated = new MemoryDeactivatedAuthors();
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

        service.maskAuthor(AUTHOR);

        assertEquals("POST_NOT_FOUND",
                assertThrows(ContentException.class, () -> service.publicPost(post.getId())).getCode());
    }

    @Test
    void aPostCreatedAfterTheDeactivationIsHiddenToo() {
        service.maskAuthor(AUTHOR);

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

        service.maskAuthor(AUTHOR);

        assertEquals(theirs.getId(), service.publicPost(theirs.getId()).getId());
        assertEquals(List.of(theirs.getId()),
                service.publicPostsByIds(List.of(mine.getId(), theirs.getId())).stream().map(Post::getId).toList());
    }

    @Test
    void theAuthorStillSeesTheirOwnPostsDuringTheGracePeriod() {
        Post post = published(AUTHOR, "Toujours la");

        service.maskAuthor(AUTHOR);

        // C'est ce qui rend la réactivation compréhensible : la personne voit
        // que rien n'a été détruit.
        assertEquals(List.of(post.getId()), service.myPosts(AUTHOR, 50).stream().map(Post::getId).toList());
        assertEquals(post.getId(), service.myPost(post.getId(), AUTHOR, false).getId());
    }

    @Test
    void cancellingRestoresEveryPostExactlyAsItWas() {
        Post before = published(AUTHOR, "Avant");
        service.maskAuthor(AUTHOR);
        Post during = published(AUTHOR, "Pendant");

        service.unmaskAuthor(AUTHOR);

        assertEquals(before.getId(), service.publicPost(before.getId()).getId());
        assertEquals(during.getId(), service.publicPost(during.getId()).getId());
        assertEquals(2, service.publicPostsByAuthor(AUTHOR, 50).size());
    }

    @Test
    void maskingTwiceChangesNothing() {
        published(AUTHOR, "Bonjour");

        service.maskAuthor(AUTHOR);
        service.maskAuthor(AUTHOR);

        assertEquals(1, deactivated.authors.size());
        service.unmaskAuthor(AUTHOR);
        // Et démasquer un auteur absent ne lève rien.
        service.unmaskAuthor(AUTHOR);
        assertTrue(deactivated.authors.isEmpty());
    }

    // ---- effacement -------------------------------------------------------

    @Test
    void erasureSoftDeletesEveryPostAndEmitsOneEventEach() {
        Post first = published(AUTHOR, "Une");
        Post second = published(AUTHOR, "Deux");
        Post theirs = published(OTHER_AUTHOR, "Pas touche");
        events.clear();

        assertEquals(2, service.eraseAuthorContent(AUTHOR, "corr-1"));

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

        assertEquals(2, service.eraseAuthorContent(AUTHOR, null));

        assertEquals(PostStatus.DELETED, repository.data.get(draft.getId()).getStatus());
        assertEquals(PostStatus.DELETED, repository.data.get(live.getId()).getStatus());
    }

    @Test
    void replayingTheErasureEmitsNothingMore() {
        published(AUTHOR, "Une");
        published(AUTHOR, "Deux");

        assertEquals(2, service.eraseAuthorContent(AUTHOR, null));
        events.clear();

        // Kafka peut redélivrer user.deleted : rien ne doit bouger.
        assertEquals(0, service.eraseAuthorContent(AUTHOR, null));
        assertTrue(events.isEmpty());
    }

    @Test
    void erasureKeepsTheAuthorMaskedSoNothingReappears() {
        published(AUTHOR, "Une");

        service.eraseAuthorContent(AUTHOR, null);

        // Un user.deletion_cancelled arrivé en retard ne doit pas rendre
        // visibles des publications déjà supprimées : elles le restent par leur
        // statut, et l'auteur reste marqué en plus.
        assertTrue(deactivated.isDeactivated(AUTHOR));
        service.unmaskAuthor(AUTHOR);
        assertTrue(service.publicPostsByAuthor(AUTHOR, 50).isEmpty());
    }

    @Test
    void erasingAnAuthorWithoutPostsIsHarmless() {
        assertEquals(0, service.eraseAuthorContent(AUTHOR, null));
        assertEquals(0, service.eraseAuthorContent(null, null));
        assertEquals(0, service.eraseAuthorContent("   ", null));
        assertTrue(events.isEmpty());
    }

    // ---- outillage --------------------------------------------------------

    private Post published(String authorId, String caption) {
        Post post = service.createDraft(authorId,
                new PostCommand(caption, PostVisibility.PUBLIC, null, List.of(), Set.of()), null);
        return service.publish(post.getId(), authorId, false, null);
    }

    /**
     * Le port des auteurs désactivés, en mémoire.
     *
     * <p>Le dépôt des publications, lui, ne filtre rien : le {@code NOT EXISTS}
     * vit dans le JPQL de {@code SpringPostRepository}. Ce double reproduit donc
     * l'exclusion dans ses méthodes publiques, pour que ces tests portent sur le
     * comportement attendu et non sur l'implémentation JPA.</p>
     */
    private class MemoryDeactivatedAuthors implements DeactivatedAuthorRepository {
        final Set<String> authors = new HashSet<>();

        public void deactivate(String authorId) {
            if (authorId != null && !authorId.isBlank()) authors.add(authorId);
        }

        public void reactivate(String authorId) {
            authors.remove(authorId);
        }

        public boolean isDeactivated(String authorId) {
            return authorId != null && authors.contains(authorId);
        }
    }

    {
        // Le dépôt en mémoire partagé avec PostApplicationServiceTests ne
        // connaît pas les auteurs désactivés : on y branche l'exclusion.
        repository.exclude(authorId -> deactivated.isDeactivated(authorId));
    }

    private static void assertNotVisible(boolean visible) {
        assertFalse(visible);
    }
}
