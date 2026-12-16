package com.yeyamo_mobile.api.content_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.content_service.domain.model.Post;
import com.yeyamo_mobile.api.content_service.domain.model.PostStatus;
import com.yeyamo_mobile.api.content_service.domain.model.PostVisibility;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;

/**
 * L'epinglage sur le profil, les commentaires fermes et le desarchivage
 * (C6c P3 et X3).
 *
 * <p>Meme depot en memoire que {@link PostApplicationServiceTests} : la suite
 * reste executable sans base de donnees.</p>
 */
class PostPinningTests {

    private final List<String> events = new ArrayList<>();
    private final PostApplicationServiceTests.MemoryPosts repository = new PostApplicationServiceTests.MemoryPosts();
    private final PostApplicationService service = new PostApplicationService(repository, new ContentOutboxPort() {
        public void append(String eventType, Post post, String correlationId, String actorId) {
            events.add(eventType);
        }

        public void append(String eventType, String aggregate, String actor, String correlation,
                Map<String, String> payload) {
        }
    }, (type, id) -> {
    });

    // ---- epinglage --------------------------------------------------------

    @Test
    @DisplayName("Trois epingles passent, la quatrieme est refusee en 409")
    void threePinsAreAllowedAndTheFourthIsRefused() {
        Post first = published("une");
        Post second = published("deux");
        Post third = published("trois");
        Post fourth = published("quatre");

        service.pin(first.getId(), "author", false, null);
        service.pin(second.getId(), "author", false, null);
        service.pin(third.getId(), "author", false, null);

        ContentException refused = assertThrows(ContentException.class,
                () -> service.pin(fourth.getId(), "author", false, null));
        assertEquals("PIN_LIMIT_REACHED", refused.getCode());
        assertEquals("Vous pouvez épingler 3 publications au maximum.", refused.getMessage());
        assertFalse(repository.findById(fourth.getId()).orElseThrow().pinned());
        assertEquals(3, repository.countPinnedByAuthor("author"));
    }

    @Test
    @DisplayName("Desepingler libere une place")
    void unpinningFreesASlot() {
        Post first = published("une");
        Post second = published("deux");
        Post third = published("trois");
        Post fourth = published("quatre");
        service.pin(first.getId(), "author", false, null);
        service.pin(second.getId(), "author", false, null);
        service.pin(third.getId(), "author", false, null);

        service.unpin(second.getId(), "author", false, null);
        Post pinned = service.pin(fourth.getId(), "author", false, null);

        assertTrue(pinned.pinned());
        assertFalse(repository.findById(second.getId()).orElseThrow().pinned());
        assertEquals(3, repository.countPinnedByAuthor("author"));
    }

    @Test
    @DisplayName("Epingler deux fois ne consomme qu'une place et ne change pas l'ordre")
    void pinningTwiceIsIdempotent() {
        Post post = published("une");
        Post pinned = service.pin(post.getId(), "author", false, null);
        events.clear();

        Post again = service.pin(post.getId(), "author", false, null);

        assertEquals(pinned.getPinnedAt(), again.getPinnedAt());
        assertEquals(1, repository.countPinnedByAuthor("author"));
        // Rien n'a change : aucun evenement ne doit partir.
        assertEquals(List.of(), events);
    }

    @Test
    @DisplayName("Desepingler une publication qui ne l'est pas ne fait rien")
    void unpinningAnUnpinnedPostDoesNothing() {
        Post post = published("une");
        events.clear();

        Post result = service.unpin(post.getId(), "author", false, null);

        assertNull(result.getPinnedAt());
        assertEquals(List.of(), events);
    }

    @Test
    @DisplayName("Seul l'auteur epingle")
    void onlyTheAuthorCanPin() {
        Post post = published("une");

        ContentException refused = assertThrows(ContentException.class,
                () -> service.pin(post.getId(), "quelqu-un-dautre", false, null));

        assertEquals("POST_FORBIDDEN", refused.getCode());
    }

    @Test
    @DisplayName("La limite se compte par auteur, pas par appelant")
    void theLimitIsCountedOnTheAuthor() {
        Post mine = published("une");
        Post other = publishedBy("autre-auteur", "sienne");
        service.pin(mine.getId(), "author", false, null);

        // Un moderateur epingle la publication d'un autre auteur : cela consomme
        // une place de CET auteur, pas une des trois du moderateur.
        service.pin(other.getId(), "moderateur", true, null);

        assertEquals(1, repository.countPinnedByAuthor("author"));
        assertEquals(1, repository.countPinnedByAuthor("autre-auteur"));
    }

    @Test
    @DisplayName("Archiver desepingle, et desarchiver ne reepingle pas")
    void archivingUnpins() {
        Post post = published("une");
        service.pin(post.getId(), "author", false, null);

        Post archived = service.archive(post.getId(), "author", false, null);
        assertFalse(archived.pinned());
        assertEquals(PostStatus.ARCHIVED, archived.getStatus());
        assertEquals(0, repository.countPinnedByAuthor("author"));

        Post back = service.unarchive(post.getId(), "author", false, null);
        assertEquals(PostStatus.PUBLISHED, back.getStatus());
        assertNull(back.getArchivedAt());
        assertFalse(back.pinned());
    }

    @Test
    @DisplayName("Supprimer desepingle aussi")
    void deletingUnpins() {
        Post post = published("une");
        service.pin(post.getId(), "author", false, null);

        service.delete(post.getId(), "author", false, null);

        assertEquals(0, repository.countPinnedByAuthor("author"));
    }

    @Test
    @DisplayName("Une publication archivee ne peut pas etre epinglee")
    void anArchivedPostCannotBePinned() {
        Post post = published("une");
        service.archive(post.getId(), "author", false, null);

        assertThrows(IllegalStateException.class, () -> service.pin(post.getId(), "author", false, null));
    }

    // ---- archives ---------------------------------------------------------

    @Test
    @DisplayName("Desarchiver emet content.post.published, l'evenement que le Feed connait")
    void unarchivingRepublishesForTheFeed() {
        Post post = published("une");
        service.archive(post.getId(), "author", false, null);
        events.clear();

        service.unarchive(post.getId(), "author", false, null);

        assertEquals(List.of("content.post.published"), events);
        // publishedAt n'a pas ete touche : le Feed exige qu'il soit non nul.
        assertNotNull(repository.findById(post.getId()).orElseThrow().getPublishedAt());
    }

    @Test
    @DisplayName("Desarchiver deux fois est sans effet la seconde fois")
    void unarchivingTwiceIsIdempotent() {
        Post post = published("une");
        service.archive(post.getId(), "author", false, null);
        service.unarchive(post.getId(), "author", false, null);
        events.clear();

        Post again = service.unarchive(post.getId(), "author", false, null);

        assertEquals(PostStatus.PUBLISHED, again.getStatus());
        assertEquals(List.of(), events);
    }

    // ---- commentaires -----------------------------------------------------

    @Test
    @DisplayName("Les commentaires sont ouverts par defaut, et se ferment")
    void commentsAreOpenByDefaultAndCanBeClosed() {
        Post post = published("une");
        assertTrue(post.isCommentsEnabled());
        events.clear();

        Post closed = service.setCommentsEnabled(post.getId(), "author", false, false, null);

        assertFalse(closed.isCommentsEnabled());
        assertEquals(List.of("content.post.updated"), events);

        events.clear();
        Post reopened = service.setCommentsEnabled(post.getId(), "author", false, true, null);
        assertTrue(reopened.isCommentsEnabled());
        assertEquals(List.of("content.post.updated"), events);
    }

    @Test
    @DisplayName("Redemander le meme etat n'emet rien")
    void askingForTheSameStateChangesNothing() {
        Post post = published("une");
        events.clear();

        Post unchanged = service.setCommentsEnabled(post.getId(), "author", false, true, null);

        assertTrue(unchanged.isCommentsEnabled());
        assertEquals(List.of(), events);
    }

    @Test
    @DisplayName("Seul l'auteur ferme les commentaires")
    void onlyTheAuthorClosesComments() {
        Post post = published("une");

        ContentException refused = assertThrows(ContentException.class,
                () -> service.setCommentsEnabled(post.getId(), "quelqu-un-dautre", false, false, null));

        assertEquals("POST_FORBIDDEN", refused.getCode());
    }

    // ---- aides ------------------------------------------------------------

    private Post published(String caption) {
        return publishedBy("author", caption);
    }

    private Post publishedBy(String authorId, String caption) {
        Post post = service.createDraft(authorId,
                new PostCommand(caption, PostVisibility.PUBLIC, null, List.of(UUID.randomUUID()), Set.of()), null);
        return service.publish(post.getId(), authorId, false, null);
    }
}
