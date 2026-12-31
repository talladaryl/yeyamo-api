package com.yeyamo_mobile.api.content_service.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.yeyamo_mobile.api.content_service.infrastructure.client.UserServiceClient;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.*;

@ExtendWith(MockitoExtension.class)
class StoryServiceTest {

    @Mock private SpringDataStoryRepository storyRepository;
    @Mock private SpringDataStoryViewRepository viewRepository;
    @Mock private UserServiceClient userServiceClient;
    @Mock private ContentOutboxPort outbox;
    @Mock private StoryCreateIdempotencyRepository idempotencyRecords;

    @InjectMocks private StoryService service;

    private UUID storyId;
    private UUID mediaId;
    private String authorId;
    private String viewerId;
    private StoryEntity story;

    @BeforeEach
    void setUp() {
        storyId = UUID.randomUUID();
        mediaId = UUID.randomUUID();
        authorId = "author-123";
        viewerId = "viewer-456";
        
        story = new StoryEntity();
        story.setId(storyId);
        story.setAuthorId(authorId);
        story.setMediaId(mediaId);
        story.setCaption("Test story");
        story.setDurationSeconds(15);
        story.setCreatedAt(Instant.now());
        story.setExpiresAt(Instant.now().plus(24, ChronoUnit.HOURS));
    }

    // ─── TESTS CRÉATION ─────────────────────────────────────────────────────────

    @Test
    void shouldCreateStory() {
        when(storyRepository.save(any(StoryEntity.class))).thenReturn(story);

        StoryEntity result = service.create(authorId, mediaId, "Test", 15, "corr-1");

        assertNotNull(result);
        verify(storyRepository).save(any(StoryEntity.class));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> payload = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq("content.story.created"), eq(storyId.toString()), eq(authorId), eq("corr-1"), payload.capture());
        assertEquals(storyId.toString(), payload.getValue().get("storyId"));
        assertFalse(payload.getValue().containsKey("postId"));
    }

    // ─── C3 M5 : POST /stories/{id}/view ────────────────────────────────────────

    /**
     * Deux vues simultanées de la même story par la même personne.
     *
     * <p>Le `existsById` ne protège de rien entre deux requêtes concurrentes, et le
     * mobile en envoie bien deux : l'anneau de story enregistre à l'ouverture, le
     * lecteur refait l'appel à la première image. La seconde heurtait la clé
     * primaire composite de `story_views` et sortait en 500 — alors que cette route
     * PROMET d'être idempotente.</p>
     *
     * <p>Cause <strong>NON VÉRIFIÉE</strong> faute de journaux serveur : ce test
     * prouve que ce chemin-là ne peut plus produire de 500.</p>
     */
    @Test
    void aConcurrentSecondViewIsSilentlySuccessful() {
        when(storyRepository.findActiveById(eq(storyId), any(Instant.class))).thenReturn(story);
        when(viewRepository.existsById(any())).thenReturn(false);
        when(viewRepository.save(any(StoryViewEntity.class)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate key"));

        assertDoesNotThrow(() -> service.recordView(storyId, viewerId, "corr-1"));

        // La vue existe déjà : aucun événement ne doit partir une seconde fois.
        verify(outbox, never()).append(eq("content.story.viewed"), anyString(), anyString(), anyString(), anyMap());
    }

    /**
     * L'événement sortant est de la télémétrie : son échec ne doit pas annuler une
     * vue déjà enregistrée en base, ni la transformer en 500.
     */
    @Test
    void anOutboxFailureDoesNotCostTheRecordedView() {
        when(storyRepository.findActiveById(eq(storyId), any(Instant.class))).thenReturn(story);
        when(viewRepository.existsById(any())).thenReturn(false);
        doThrow(new IllegalStateException("outbox unavailable"))
                .when(outbox).append(anyString(), anyString(), anyString(), any(), anyMap());

        assertDoesNotThrow(() -> service.recordView(storyId, viewerId, "corr-1"));

        verify(viewRepository).save(any(StoryViewEntity.class));
    }

    /** Le chemin normal reste inchangé : la vue est enregistrée et l'événement part. */
    @Test
    void aFirstViewIsRecordedAndAnnounced() {
        when(storyRepository.findActiveById(eq(storyId), any(Instant.class))).thenReturn(story);
        when(viewRepository.existsById(any())).thenReturn(false);

        service.recordView(storyId, viewerId, "corr-1");

        verify(viewRepository).save(any(StoryViewEntity.class));
        verify(outbox).append(eq("content.story.viewed"), eq(storyId.toString()), eq(viewerId), eq("corr-1"), anyMap());
    }

    // ─── TESTS LECTURE ──────────────────────────────────────────────────────────

    @Test
    void shouldGetActiveStoriesForUser() {
        List<String> followingIds = List.of("user1", "user2");
        when(userServiceClient.getFollowingIds(viewerId)).thenReturn(followingIds);
        when(storyRepository.findActiveStoriesByAuthors(argThat(ids -> ids.containsAll(List.of(viewerId, "user1", "user2"))), any(Instant.class)))
                .thenReturn(List.of(story));
        /*
         * G3 R52. Le comptage passe desormais par countViewers, qui exclut l'auteur.
         * La regle est RENFORCEE, pas relachee : on exige en plus que l'auteur de la
         * story figure dans la liste des identifiants exclus.
         */
        when(viewRepository.countViewers(eq(storyId), argThat(excluded -> excluded.contains(story.getAuthorId()))))
                .thenReturn(5L);
        when(viewRepository.existsByStoryIdAndViewerId(storyId, viewerId)).thenReturn(false);

        List<StoryService.StoryWithViews> result = service.getActiveStoriesForUser(viewerId);

        assertEquals(1, result.size());
        assertEquals(5L, result.get(0).viewCount());
        assertFalse(result.get(0).viewedByMe());
    }

    @Test
    void shouldReturnEmptyWhenNoFollowing() {
        when(userServiceClient.getFollowingIds(viewerId)).thenReturn(List.of());

        List<StoryService.StoryWithViews> result = service.getActiveStoriesForUser(viewerId);

        assertTrue(result.isEmpty());
        verify(storyRepository).findActiveStoriesByAuthors(eq(List.of(viewerId)), any());
    }

    @Test
    void replaysTheSameAuthorScopedCreateKeyWithoutCreatingAnotherStory() {
        when(idempotencyRecords.findByAuthorIdAndIdempotencyKey(authorId, "story-create-1"))
                .thenReturn(Optional.of(StoryCreateIdempotencyEntity.of(authorId, "story-create-1", storyId)));
        when(storyRepository.findById(storyId)).thenReturn(Optional.of(story));

        StoryEntity result = service.create(authorId, mediaId, "Test", 15, null, "corr-1", "story-create-1");

        assertEquals(storyId, result.getId());
        verify(storyRepository, never()).save(any(StoryEntity.class));
        verify(outbox, never()).append(anyString(), anyString(), anyString(), anyString(), anyMap());
    }

    @Test
    void includesTheViewerOwnStoryAndForwardsTheBearerTokenToResolveFollowing() {
        when(userServiceClient.getFollowingIds(viewerId, "token-value")).thenReturn(List.of(authorId));
        when(storyRepository.findActiveStoriesByAuthors(
                argThat(ids -> ids.containsAll(List.of(viewerId, authorId))), any(Instant.class)))
                .thenReturn(List.of(story));
        when(viewRepository.countViewers(eq(storyId), anyList())).thenReturn(0L);
        when(viewRepository.existsByStoryIdAndViewerId(storyId, viewerId)).thenReturn(false);

        List<StoryService.StoryWithViews> result = service.getActiveStoriesForUser(viewerId, "token-value");

        assertEquals(1, result.size());
        verify(userServiceClient).getFollowingIds(viewerId, "token-value");
    }

    @Test
    void shouldGetActiveStory() {
        when(storyRepository.findActiveById(eq(storyId), any(Instant.class))).thenReturn(story);

        StoryEntity result = service.getActiveStory(storyId);

        assertNotNull(result);
        assertEquals(storyId, result.getId());
    }

    @Test
    void shouldThrow404WhenStoryExpired() {
        when(storyRepository.findActiveById(eq(storyId), any(Instant.class))).thenReturn(null);

        ContentException ex = assertThrows(ContentException.class,
                () -> service.getActiveStory(storyId));

        assertEquals("STORY_NOT_FOUND", ex.getCode());
    }

    // ─── TESTS VUES ─────────────────────────────────────────────────────────────

    @Test
    void shouldRecordView() {
        when(storyRepository.findActiveById(eq(storyId), any(Instant.class))).thenReturn(story);
        when(viewRepository.existsById(any(StoryViewEntity.StoryViewId.class))).thenReturn(false);

        assertDoesNotThrow(() -> service.recordView(storyId, viewerId, "corr-1"));

        verify(viewRepository).save(any(StoryViewEntity.class));
        verify(outbox).append(eq("content.story.viewed"), anyString(), anyString(), anyString(), anyMap());
    }

    @Test
    void shouldBeIdempotentWhenViewExists() {
        when(storyRepository.findActiveById(eq(storyId), any(Instant.class))).thenReturn(story);
        when(viewRepository.existsById(any(StoryViewEntity.StoryViewId.class))).thenReturn(true);

        // Ne doit pas lever d'exception
        assertDoesNotThrow(() -> service.recordView(storyId, viewerId, "corr-1"));

        // Ne doit pas sauvegarder ni publier d'événement
        verify(viewRepository, never()).save(any());
        verify(outbox, never()).append(anyString(), anyString(), anyString(), anyString(), anyMap());
    }

    @Test
    void shouldFailRecordViewForExpiredStory() {
        when(storyRepository.findActiveById(eq(storyId), any(Instant.class))).thenReturn(null);

        ContentException ex = assertThrows(ContentException.class,
                () -> service.recordView(storyId, viewerId, "corr-1"));

        assertEquals("STORY_NOT_FOUND", ex.getCode());
        verify(viewRepository, never()).save(any());
    }

    // ─── TESTS SUPPRESSION ──────────────────────────────────────────────────────

    @Test
    void shouldDeleteStoryAsAuthor() {
        when(storyRepository.findById(storyId)).thenReturn(Optional.of(story));
        when(storyRepository.save(any(StoryEntity.class))).thenReturn(story);

        assertDoesNotThrow(() -> service.delete(storyId, authorId, "corr-1"));

        verify(storyRepository).save(any(StoryEntity.class));
        verify(outbox).append(eq("content.story.deleted"), anyString(), anyString(), anyString(), anyMap());
    }

    @Test
    void shouldFailDeleteAsNonAuthor() {
        when(storyRepository.findById(storyId)).thenReturn(Optional.of(story));

        ContentException ex = assertThrows(ContentException.class,
                () -> service.delete(storyId, "other-user", "corr-1"));

        assertEquals("STORY_FORBIDDEN", ex.getCode());
        verify(storyRepository, never()).save(any());
    }

    // ─── TESTS EXPIRATION ───────────────────────────────────────────────────────

    @Test
    void shouldMarkExpiredStories() {
        StoryEntity expiredStory1 = new StoryEntity();
        expiredStory1.setId(UUID.randomUUID());
        expiredStory1.setExpiresAt(Instant.now().minus(1, ChronoUnit.HOURS));

        StoryEntity expiredStory2 = new StoryEntity();
        expiredStory2.setId(UUID.randomUUID());
        expiredStory2.setExpiresAt(Instant.now().minus(2, ChronoUnit.HOURS));

        when(storyRepository.findExpiredStories(any(Instant.class)))
                .thenReturn(List.of(expiredStory1, expiredStory2));
        when(storyRepository.save(any(StoryEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        int marked = service.markExpiredStories();

        assertEquals(2, marked);
        verify(storyRepository, times(2)).save(any(StoryEntity.class));
    }

    @Test
    void shouldReturnZeroWhenNoExpiredStories() {
        when(storyRepository.findExpiredStories(any(Instant.class))).thenReturn(List.of());

        int marked = service.markExpiredStories();

        assertEquals(0, marked);
        verify(storyRepository, never()).save(any());
    }
}
