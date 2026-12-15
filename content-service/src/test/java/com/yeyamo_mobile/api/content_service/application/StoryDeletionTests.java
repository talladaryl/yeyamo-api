package com.yeyamo_mobile.api.content_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.content_service.infrastructure.client.UserServiceClient;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.SpringDataStoryRepository;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.SpringDataStoryViewRepository;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.StoryEntity;

/**
 * C6b-2 S2 — la suppression d'une story.
 *
 * <p>Le serveur seul tranche : propriétaire uniquement, et une story déjà
 * supprimée est introuvable. Sans ce dernier garde, un second appel répondait
 * 204, réécrivait {@code deleted_at} et émettait une seconde fois l'événement
 * de suppression — ce que la visionneuse peut déclencher en enchaînant.</p>
 */
class StoryDeletionTests {

    private static final String AUTHOR = "author-123";
    private static final UUID STORY = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private final SpringDataStoryRepository stories = mock(SpringDataStoryRepository.class);
    private final SpringDataStoryViewRepository views = mock(SpringDataStoryViewRepository.class);
    private final ContentOutboxPort outbox = mock(ContentOutboxPort.class);
    private final StoryService service =
            new StoryService(stories, views, mock(UserServiceClient.class), outbox);

    private StoryEntity story;

    @BeforeEach
    void setUp() {
        story = new StoryEntity();
        story.setId(STORY);
        story.setAuthorId(AUTHOR);
        story.setMediaId(UUID.randomUUID());
        story.setDurationSeconds(15);
        story.setCreatedAt(Instant.now().minus(1, ChronoUnit.HOURS));
        story.setExpiresAt(Instant.now().plus(23, ChronoUnit.HOURS));
        when(stories.findById(STORY)).thenReturn(Optional.of(story));
    }

    @Test
    @DisplayName("L'auteur supprime sa story : suppression logique et événement émis")
    void theAuthorDeletesTheirStory() {
        service.delete(STORY, AUTHOR, "correlation-1");

        assertNotNull(story.getDeletedAt(), "la suppression est logique, pas physique");
        verify(stories).save(story);
        verify(outbox).append(org.mockito.ArgumentMatchers.eq("content.story.deleted"), anyString(),
                org.mockito.ArgumentMatchers.eq(AUTHOR), anyString(), any());
    }

    @Test
    @DisplayName("Un autre compte reçoit un refus de droit, et rien n'est modifié")
    void anotherAccountIsRefused() {
        ContentException refused = assertThrows(ContentException.class,
                () -> service.delete(STORY, "intrus-9", "correlation-1"));

        assertEquals("STORY_FORBIDDEN", refused.getCode());
        // Le code se termine par FORBIDDEN : GlobalExceptionHandler le rend en 403.
        assertTrue(refused.getCode().endsWith("FORBIDDEN"));
        assertEquals(null, story.getDeletedAt());
        verify(stories, never()).save(any());
        verify(outbox, never()).append(anyString(), anyString(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("Une story déjà supprimée est introuvable, et l'événement ne part pas deux fois")
    void anAlreadyDeletedStoryIsNotFound() {
        story.setDeletedAt(Instant.now().minus(5, ChronoUnit.MINUTES));

        ContentException refused = assertThrows(ContentException.class,
                () -> service.delete(STORY, AUTHOR, "correlation-1"));

        assertEquals("STORY_NOT_FOUND", refused.getCode());
        verify(stories, never()).save(any());
        verify(outbox, never()).append(anyString(), anyString(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("Une story inexistante est introuvable")
    void anUnknownStoryIsNotFound() {
        UUID unknown = UUID.randomUUID();
        when(stories.findById(unknown)).thenReturn(Optional.empty());

        ContentException refused = assertThrows(ContentException.class,
                () -> service.delete(unknown, AUTHOR, "correlation-1"));

        assertEquals("STORY_NOT_FOUND", refused.getCode());
    }

    @Test
    @DisplayName("Après suppression, elle sort de la liste des vues")
    void aDeletedStoryLeavesTheViewersList() {
        story.setDeletedAt(Instant.now());

        ContentException refused = assertThrows(ContentException.class,
                () -> service.viewers(STORY, AUTHOR, null, null));

        // `viewers` filtre `deletedAt == null` : la liste des vues disparaît avec
        // la story, sans requête supplémentaire.
        assertEquals("STORY_NOT_FOUND", refused.getCode());
    }
}
