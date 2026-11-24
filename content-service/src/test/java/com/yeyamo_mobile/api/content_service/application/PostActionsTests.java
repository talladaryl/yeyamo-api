package com.yeyamo_mobile.api.content_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.content_service.domain.model.Post;
import com.yeyamo_mobile.api.content_service.domain.model.PostStatus;
import com.yeyamo_mobile.api.content_service.domain.model.PostVisibility;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;

/**
 * The two actions a viewer can take on a post they wrote: correct the caption,
 * and delete it.
 *
 * <p>Uses the same in-memory repository as
 * {@link PostApplicationServiceTests}, so the suite stays runnable without a
 * database.</p>
 */
class PostActionsTests {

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

    // ---- caption ----------------------------------------------------------

    @Test
    void theAuthorCanCorrectTheCaptionAndTheChangeIsRecorded() {
        Post post = published("Premiere version");
        events.clear();

        Post edited = service.editCaption(post.getId(), "author", false, "  Seconde version  ", "corr-1");

        assertEquals("Seconde version", edited.getCaption());
        // editedAt is what makes the mobile client show "Modifié"; updatedAt
        // alone could not, it also moves on archive or visibility changes.
        assertNotNull(edited.getEditedAt());
        assertEquals(PostStatus.PUBLISHED, edited.getStatus());
        // The Feed projection already consumes this event type.
        assertEquals(List.of("content.post.updated"), events);
    }

    @Test
    void aStrangerCannotCorrectTheCaption() {
        Post post = published("Premiere version");

        ContentException failure = assertThrows(ContentException.class,
                () -> service.editCaption(post.getId(), "intruder", false, "Detourne", null));

        assertEquals("POST_FORBIDDEN", failure.getCode());
        assertEquals("Premiere version", repository.data.get(post.getId()).getCaption());
    }

    @Test
    void aModeratorCanCorrectTheCaption() {
        Post post = published("Premiere version");
        assertEquals("Corrige", service.editCaption(post.getId(), "moderator", true, "Corrige", null).getCaption());
    }

    @Test
    void anUnknownPostAnswersNotFound() {
        ContentException failure = assertThrows(ContentException.class,
                () -> service.editCaption(UUID.randomUUID(), "author", false, "Texte", null));
        assertEquals("POST_NOT_FOUND", failure.getCode());
    }

    @Test
    void aCaptionOverTheLimitIsRefusedWithItsOwnCode() {
        Post post = published("Premiere version");

        ContentException failure = assertThrows(ContentException.class,
                () -> service.editCaption(post.getId(), "author", false, "a".repeat(5001), null));

        // Its own code, not INVALID_POST_OPERATION: the mobile client shows the
        // limit under the field.
        assertEquals("CAPTION_TOO_LONG", failure.getCode());
        assertEquals("Premiere version", repository.data.get(post.getId()).getCaption());
    }

    @Test
    void aCaptionExactlyAtTheLimitIsAccepted() {
        Post post = published("Premiere version");
        assertEquals(5000, service.editCaption(post.getId(), "author", false, "a".repeat(5000), null)
                .getCaption().length());
    }

    @Test
    void anEmptyCaptionRemovesTheTextWhenThePostCarriesMedia() {
        Post post = publishedWithMedia("Premiere version");

        Post edited = service.editCaption(post.getId(), "author", false, "   ", null);

        assertNull(edited.getCaption());
        assertNotNull(edited.getEditedAt());
    }

    @Test
    void aPostWithoutMediaCannotHaveItsCaptionEmptied() {
        Post post = published("Seul texte");

        // Meme regle que publish() : sans media, vider la legende ne laisserait
        // rien a voir. Meme message, donc meme code INVALID_POST_OPERATION que
        // le GlobalExceptionHandler produit pour IllegalStateException.
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> service.editCaption(post.getId(), "author", false, "   ", null));

        assertEquals("A post requires a caption or media", failure.getMessage());
        assertEquals("Seul texte", repository.data.get(post.getId()).getCaption());
    }

    @Test
    void aPostWithoutMediaCanStillHaveItsCaptionRewritten() {
        Post post = published("Seul texte");

        assertEquals("Texte corrige",
                service.editCaption(post.getId(), "author", false, "Texte corrige", null).getCaption());
    }

    @Test
    void aFreshPostHasNoEditMark() {
        assertNull(published("Premiere version").getEditedAt());
    }

    // ---- delete -----------------------------------------------------------

    @Test
    void deletingTwiceSucceedsTwiceAndEmitsOneEvent() {
        Post post = published("A supprimer");
        events.clear();

        service.delete(post.getId(), "author", false, "corr-1");
        // The second call is what a retry after a dropped connection looks
        // like. It used to answer 404 although the post was gone as asked.
        service.delete(post.getId(), "author", false, "corr-2");

        assertEquals(List.of("content.post.deleted"), events);
        assertEquals(PostStatus.DELETED, repository.data.get(post.getId()).getStatus());
    }

    @Test
    void deletingAPostThatNeverExistedStillAnswersNotFound() {
        ContentException failure = assertThrows(ContentException.class,
                () -> service.delete(UUID.randomUUID(), "author", false, null));
        assertEquals("POST_NOT_FOUND", failure.getCode());
    }

    @Test
    void aStrangerGetsForbiddenEvenOnAnAlreadyDeletedPost() {
        Post post = published("A supprimer");
        service.delete(post.getId(), "author", false, null);

        ContentException failure = assertThrows(ContentException.class,
                () -> service.delete(post.getId(), "intruder", false, null));

        // Ownership is checked before idempotency, so a stranger never learns
        // that the identifier once existed.
        assertEquals("POST_FORBIDDEN", failure.getCode());
    }

    @Test
    void aDeletedPostIsNoLongerReadableNorEditable() {
        Post post = published("A supprimer");
        service.delete(post.getId(), "author", false, null);

        assertEquals("POST_NOT_FOUND",
                assertThrows(ContentException.class, () -> service.publicPost(post.getId())).getCode());
        assertEquals("POST_NOT_FOUND",
                assertThrows(ContentException.class,
                        () -> service.editCaption(post.getId(), "author", false, "Texte", null)).getCode());
        assertTrue(service.publicPostsByAuthor("author", 50).isEmpty());
    }

    // ---- helper -----------------------------------------------------------

    private Post published(String caption) {
        Post post = service.createDraft("author",
                new PostCommand(caption, PostVisibility.PUBLIC, null, List.of(), Set.of()), null);
        return service.publish(post.getId(), "author", false, null);
    }

    /** Une publication qui porte un media : sa legende peut etre videe. */
    private Post publishedWithMedia(String caption) {
        Post post = service.createDraft("author", new PostCommand(caption, PostVisibility.PUBLIC, null,
                List.of(java.util.UUID.randomUUID()), Set.of()), null);
        return service.publish(post.getId(), "author", false, null);
    }
}
