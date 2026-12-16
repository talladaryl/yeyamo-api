package com.yeyamo_mobile.api.content_service.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.yeyamo_mobile.api.content_service.domain.model.Post;
import com.yeyamo_mobile.api.content_service.domain.model.PostReferenceType;
import com.yeyamo_mobile.api.content_service.domain.model.PostVisibility;
import com.yeyamo_mobile.api.content_service.infrastructure.client.UserServiceClient;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.SpringDataStoryRepository;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.SpringDataStoryViewRepository;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.StoryEntity;

/**
 * Partager une publication en story (C6c P4).
 *
 * <p>Ce qui compte ici : la story porte le MEME {@code mediaId} que la
 * publication -- aucun media n'est renvoye -- et elle garde le lien vers elle.
 * Le controle que le media appartient bien a la publication est fait par le
 * serveur : sans lui, une story pourrait annoncer « Voir la publication » en
 * montrant une image qui n'en vient pas.</p>
 */
class StorySharedPostTests {

    private final SpringDataStoryRepository stories = mock(SpringDataStoryRepository.class);
    private final ContentOutboxPort outbox = mock(ContentOutboxPort.class);
    private final PostApplicationServiceTests.MemoryPosts posts = new PostApplicationServiceTests.MemoryPosts();
    private StoryService service;

    private Post post;
    private UUID firstMedia;

    @BeforeEach
    void setUp() {
        service = new StoryService(stories, mock(SpringDataStoryViewRepository.class),
                mock(UserServiceClient.class), outbox, null, null);
        service.setPosts(posts);
        when(stories.save(any(StoryEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        firstMedia = UUID.randomUUID();
        post = Post.draft("author", "Une publication", PostVisibility.PUBLIC, null,
                List.of(firstMedia, UUID.randomUUID()), Set.of());
        post.publish();
        posts.save(post);
    }

    @Test
    @DisplayName("La story reutilise le media de la publication et garde le lien")
    void theStoryKeepsTheMediaAndTheLink() {
        StoryEntity story = service.create("author", firstMedia, null, 15, null,
                PostReferenceType.NONE, null, "corr-1", null, null, post.getId());

        assertThat(story.getMediaId()).isEqualTo(firstMedia);
        assertThat(story.getSharedPostId()).isEqualTo(post.getId());
        // La reference de catalogue n'est pas detournee : une publication n'est
        // ni un lieu, ni un evenement, ni une oeuvre.
        assertThat(story.getReferenceType()).isEqualTo(PostReferenceType.NONE);
        assertThat(story.getReferenceId()).isNull();
    }

    @Test
    @DisplayName("L'evenement de creation porte l'identifiant de la publication")
    void theCreationEventCarriesTheSharedPost() {
        service.create("author", firstMedia, null, 15, null,
                PostReferenceType.NONE, null, "corr-1", null, null, post.getId());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Map<String, String>> payload = ArgumentCaptor.forClass(java.util.Map.class);
        verify(outbox).append(org.mockito.ArgumentMatchers.eq("content.story.created"),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq("corr-1"), payload.capture());
        assertThat(payload.getValue()).containsEntry("sharedPostId", post.getId().toString());
    }

    @Test
    @DisplayName("Un media qui n'appartient pas a la publication est refuse")
    void aMediaFromAnotherPostIsRefused() {
        UUID foreignMedia = UUID.randomUUID();

        assertThatThrownBy(() -> service.create("author", foreignMedia, null, 15, null,
                PostReferenceType.NONE, null, "corr-1", null, null, post.getId()))
                .isInstanceOf(ContentException.class)
                .extracting(exception -> ((ContentException) exception).getCode())
                .isEqualTo("SHARED_POST_MEDIA_MISMATCH");
        verify(stories, never()).save(any(StoryEntity.class));
    }

    @Test
    @DisplayName("Une publication inconnue ou supprimee est refusee")
    void anUnknownOrDeletedPostIsRefused() {
        assertThatThrownBy(() -> service.create("author", firstMedia, null, 15, null,
                PostReferenceType.NONE, null, "corr-1", null, null, UUID.randomUUID()))
                .isInstanceOf(ContentException.class)
                .extracting(exception -> ((ContentException) exception).getCode())
                .isEqualTo("POST_NOT_FOUND");

        post.delete();
        posts.save(post);
        assertThatThrownBy(() -> service.create("author", firstMedia, null, 15, null,
                PostReferenceType.NONE, null, "corr-1", null, null, post.getId()))
                .isInstanceOf(ContentException.class)
                .extracting(exception -> ((ContentException) exception).getCode())
                .isEqualTo("POST_NOT_FOUND");
    }

    @Test
    @DisplayName("Une story ordinaire n'est pas touchee par ce controle")
    void aPlainStoryIsUnaffected() {
        StoryEntity story = service.create("author", UUID.randomUUID(), "Bonjour", 15, "corr-1");

        assertThat(story.getSharedPostId()).isNull();
        assertThat(posts.findById(post.getId())).isPresent();
    }

    @Test
    @DisplayName("Sans depot de publications, le partage est refuse, jamais accepte sans controle")
    void withoutThePostRepositoryTheShareIsRefused() {
        StoryService withoutPosts = new StoryService(stories, mock(SpringDataStoryViewRepository.class),
                mock(UserServiceClient.class), outbox, null, null);

        assertThatThrownBy(() -> withoutPosts.create("author", firstMedia, null, 15, null,
                PostReferenceType.NONE, null, "corr-1", null, null, post.getId()))
                .isInstanceOf(ContentException.class)
                .extracting(exception -> ((ContentException) exception).getCode())
                .isEqualTo("SHARED_POST_UNAVAILABLE");

        // Une story ordinaire continue de passer.
        assertThat(withoutPosts.create("author", UUID.randomUUID(), null, 15, "corr-2")).isNotNull();
    }

    @Test
    @DisplayName("Le partage marche aussi depuis la publication d'un autre auteur")
    void sharingSomeoneElsePostIsAllowed() {
        StoryEntity story = service.create("un-autre-compte", firstMedia, null, 15, null,
                PostReferenceType.NONE, null, "corr-1", null, null, post.getId());

        assertThat(story.getAuthorId()).isEqualTo("un-autre-compte");
        assertThat(story.getSharedPostId()).isEqualTo(post.getId());
    }
}
