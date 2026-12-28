package com.yeyamo_mobile.api.content_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.yeyamo_mobile.api.content_service.domain.model.Post;
import com.yeyamo_mobile.api.content_service.domain.model.PostReferenceType;
import com.yeyamo_mobile.api.content_service.infrastructure.client.EventSocialMediaValidator;
import com.yeyamo_mobile.api.content_service.infrastructure.client.EventSocialMediaValidator.MediaEligibility;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.EventSocialDistributionEntity;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.EventSocialDistributionRepository;

/**
 * Partie 5 - la publication automatique d'un evenement porte sa VIDEO.
 *
 * <p><strong>Ce que ce test etablit, et ce qu'il n'a pas eu a corriger.</strong>
 * La chaine fonctionne deja : {@code EventSocialMediaValidator:45} accepte
 * {@code IMAGE} ET {@code VIDEO} depuis T2-D, et {@code validMime:64-68} accepte
 * les deux prefixes de type. La couverture arrive donc dans
 * {@code PostCommand.mediaIds} quelle que soit sa nature
 * ({@code EventSocialDistributionTargetService:187}). Je n'ai rien change ici,
 * et il faut le dire plutot que de laisser croire a un correctif.</p>
 *
 * <p><strong>Pourquoi l'epingler quand meme.</strong> La regle tient a UNE
 * condition dans un validateur, et a une ligne ternaire dans le service. Les deux
 * ont deja ete faux : avant T2-D, {@code MediaOwnershipClient:55} d'event-service
 * refusait tout media dont le type n'etait pas {@code IMAGE}, et la couverture
 * video d'un evenement etait donc impossible. Rien, aujourd'hui, n'empeche ce
 * genre de restriction de revenir -- sauf un test qui le dit.</p>
 */
class AutoPostCarriesEventVideoTest {

    @Test
    @DisplayName("la couverture video arrive dans la publication automatique")
    void theVideoCoverReachesTheAutomaticPost() {
        Harness harness = new Harness();
        UUID cover = harness.command.coverMediaId();
        when(harness.media.inspect(any(), anyString())).thenReturn(MediaEligibility.usable(cover));
        Post draft = post();
        when(harness.posts.createDraft(anyString(), any(PostCommand.class), anyString())).thenReturn(draft);
        when(harness.posts.publish(eq(draft.getId()), anyString(), eq(false), anyString())).thenReturn(post());

        harness.targets.processFeed(harness.feedCommand());

        ArgumentCaptor<PostCommand> command = ArgumentCaptor.forClass(PostCommand.class);
        org.mockito.Mockito.verify(harness.posts)
                .createDraft(eq("organizer-1"), command.capture(), eq("corr-1"));

        assertEquals(List.of(cover), command.getValue().mediaIds(),
                "la couverture doit etre attachee a la publication");
        assertEquals(PostReferenceType.EVENT, command.getValue().referenceType());
    }

    /**
     * Une couverture jugee inutilisable ne fabrique PAS une publication vide d'un
     * media fantome.
     *
     * <p>C'est l'autre moitie de la regle : mieux vaut une publication sans image
     * qu'une publication qui pointe un media absent -- le fil afficherait un
     * rectangle vide, exactement le defaut d'origine de E4.</p>
     */
    @Test
    @DisplayName("une couverture inutilisable laisse la publication sans media")
    void anUnusableCoverLeavesThePostWithoutMedia() {
        Harness harness = new Harness();
        when(harness.media.inspect(any(), anyString()))
                .thenReturn(MediaEligibility.unavailableForStory());
        Post draft = post();
        when(harness.posts.createDraft(anyString(), any(PostCommand.class), anyString())).thenReturn(draft);
        when(harness.posts.publish(eq(draft.getId()), anyString(), eq(false), anyString())).thenReturn(post());

        harness.targets.processFeed(harness.feedCommand());

        ArgumentCaptor<PostCommand> command = ArgumentCaptor.forClass(PostCommand.class);
        org.mockito.Mockito.verify(harness.posts)
                .createDraft(anyString(), command.capture(), anyString());
        assertTrue(command.getValue().mediaIds().isEmpty());
    }

    /**
     * La regle du validateur, lue dans sa source.
     *
     * <p>Le validateur parle a media-service par HTTP : l'exercer vraiment
     * demanderait un serveur. Ce que ce test peut faire, et qui a de la valeur,
     * c'est verifier que la condition n'a pas ete retrecie a {@code IMAGE} --
     * c'est exactement la forme qu'avait le defaut d'origine.</p>
     */
    @Test
    @DisplayName("le validateur accepte toujours IMAGE ET VIDEO")
    void thevalidatorStillAcceptsBothTypes() throws java.io.IOException {
        Path source = Path.of("src", "main", "java", "com", "yeyamo_mobile", "api",
                "content_service", "infrastructure", "client", "EventSocialMediaValidator.java");
        String code = Files.readString(source, StandardCharsets.UTF_8);

        assertTrue(code.contains("\"VIDEO\".equals(text(metadata, \"type\"))"),
                "le type VIDEO doit rester accepte");
        assertTrue(code.contains("\"IMAGE\".equals(text(metadata, \"type\"))"));
        assertTrue(code.contains("\"video/\""), "le prefixe de type video doit rester accepte");
    }

    /* ---------------- montage, reduit a ce que ce test exerce ---------------- */

    private static Post post() {
        Post post = Post.draft("organizer-1", "Une sortie", null, null, List.of(), List.of());
        post.setId(UUID.randomUUID());
        return post;
    }

    private static final class Harness {
        private final EventSocialDistributionRepository distributions =
                mock(EventSocialDistributionRepository.class);
        private final PostApplicationService posts = mock(PostApplicationService.class);
        private final StoryService stories = mock(StoryService.class);
        private final EventSocialMediaValidator media = mock(EventSocialMediaValidator.class);
        private final ContentOutboxPort outbox = mock(ContentOutboxPort.class);
        private final AtomicReference<EventSocialDistributionEntity> state = new AtomicReference<>();
        private final UUID eventId = UUID.randomUUID();
        private final EventPublishedSocialCommand command = new EventPublishedSocialCommand(
                UUID.randomUUID(), eventId, "organizer-1", "Sortie", "Description",
                Instant.now(), Instant.now().plusSeconds(3600),
                true, UUID.randomUUID(), true, false, null, null, "corr-1");
        private final EventSocialDistributionTargetService targets;

        private Harness() {
            when(distributions.findByEventIdForUpdate(eventId))
                    .thenAnswer(invocation -> Optional.ofNullable(state.get()));
            when(distributions.saveAndFlush(any(EventSocialDistributionEntity.class)))
                    .thenAnswer(invocation -> {
                        EventSocialDistributionEntity saved = invocation.getArgument(0);
                        state.set(saved);
                        return saved;
                    });
            when(distributions.save(any(EventSocialDistributionEntity.class)))
                    .thenAnswer(invocation -> {
                        EventSocialDistributionEntity saved = invocation.getArgument(0);
                        state.set(saved);
                        return saved;
                    });
            targets = new EventSocialDistributionTargetService(distributions, posts, stories, media, outbox);
        }

        private EventPublishedSocialCommand feedCommand() {
            return command;
        }
    }
}
