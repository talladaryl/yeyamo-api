package com.yeyamo_mobile.api.content_service.application;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.content_service.domain.model.Post;
import com.yeyamo_mobile.api.content_service.domain.model.PostReferenceType;
import com.yeyamo_mobile.api.content_service.domain.model.PostVisibility;
import com.yeyamo_mobile.api.content_service.infrastructure.client.EventSocialMediaValidator;
import com.yeyamo_mobile.api.content_service.infrastructure.client.EventSocialMediaValidator.MediaEligibility;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.EventSocialDistributionEntity;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.EventSocialDistributionRepository;
import com.yeyamo_mobile.shared.geography.GeographicFields;

/** Executes each social target in its own transaction so one target can retry independently. */
@Service
public class EventSocialDistributionTargetService {
    private static final Logger log = LoggerFactory.getLogger(EventSocialDistributionTargetService.class);
    static final String NOT_REQUESTED = "NOT_REQUESTED";
    static final String PENDING = "PENDING_MODERATION";
    static final String PROCESSING = "PROCESSING";
    static final String PUBLISHED = "PUBLISHED";
    static final String SKIPPED_NO_MEDIA = "SKIPPED_NO_MEDIA";
    static final String SKIPPED_PRIVATE_EVENT = "SKIPPED_PRIVATE_EVENT";
    static final String FAILED = "FAILED";

    private final EventSocialDistributionRepository distributions;
    private final PostApplicationService posts;
    private final StoryService stories;
    private final EventSocialMediaValidator media;
    private final ContentOutboxPort outbox;

    public EventSocialDistributionTargetService(
            EventSocialDistributionRepository distributions,
            PostApplicationService posts,
            StoryService stories,
            EventSocialMediaValidator media,
            ContentOutboxPort outbox) {
        this.distributions = distributions;
        this.posts = posts;
        this.stories = stories;
        this.media = media;
        this.outbox = outbox;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void processFeed(EventPublishedSocialCommand command) {
        EventSocialDistributionEntity distribution = distributionForUpdate(command);
        if (!distribution.isFeedRequested() || terminal(distribution.getFeedStatus())) {
            return;
        }
        if (!command.publicEvent()) {
            distribution.setFeedStatus(SKIPPED_PRIVATE_EVENT);
            distribution.setFeedError("EVENT_NOT_PUBLIC");
            touch(distribution);
            distributions.save(distribution);
            publishResult(command, "FEED", SKIPPED_PRIVATE_EVENT, null, "EVENT_NOT_PUBLIC");
            return;
        }

        distribution.setFeedStatus(PROCESSING);
        MediaEligibility cover = media.inspect(command.coverMediaId(), command.organizerUserId());
        Post draft = posts.createDraft(
                command.organizerUserId(),
                postCommand(command, cover),
                command.correlationId());
        Post published = posts.publish(draft.getId(), command.organizerUserId(), false, command.correlationId());

        distribution.setFeedStatus(PUBLISHED);
        distribution.setPostId(published.getId());
        distribution.setFeedError(null);
        touch(distribution);
        distributions.save(distribution);
        publishResult(command, "FEED", PUBLISHED, published.getId(), null);
        log.info("event=OUTING_FEED_PROJECTED outingId={} postId={} correlationId={}", command.eventId(), published.getId(), command.correlationId());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void processStory(EventPublishedSocialCommand command) {
        EventSocialDistributionEntity distribution = distributionForUpdate(command);
        if (!distribution.isStoryRequested() || terminal(distribution.getStoryStatus())) {
            return;
        }
        if (!command.publicEvent()) {
            distribution.setStoryStatus(SKIPPED_PRIVATE_EVENT);
            distribution.setStoryError("EVENT_NOT_PUBLIC");
            touch(distribution);
            distributions.save(distribution);
            publishResult(command, "STORY", SKIPPED_PRIVATE_EVENT, null, "EVENT_NOT_PUBLIC");
            return;
        }

        distribution.setStoryStatus(PROCESSING);
        MediaEligibility cover = media.inspect(command.coverMediaId(), command.organizerUserId());
        if (!cover.usableForSocialContent()) {
            distribution.setStoryStatus(SKIPPED_NO_MEDIA);
            distribution.setStoryError("NO_ELIGIBLE_COVER_MEDIA");
            touch(distribution);
            distributions.save(distribution);
            publishResult(command, "STORY", SKIPPED_NO_MEDIA, null, "NO_ELIGIBLE_COVER_MEDIA");
            return;
        }

        var story = stories.create(
                command.organizerUserId(),
                cover.mediaId(),
                command.socialCaption(),
                15,
                geography(command),
                PostReferenceType.EVENT,
                command.eventId().toString(),
                command.correlationId());

        distribution.setStoryStatus(PUBLISHED);
        distribution.setStoryId(story.getId());
        distribution.setStoryError(null);
        touch(distribution);
        distributions.save(distribution);
        publishResult(command, "STORY", PUBLISHED, story.getId(), null);
        log.info("event=OUTING_STORY_CREATED outingId={} storyId={} correlationId={}", command.eventId(), story.getId(), command.correlationId());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(EventPublishedSocialCommand command, String target, RuntimeException failure) {
        EventSocialDistributionEntity distribution = distributionForUpdate(command);
        String reason = reason(failure);
        if ("FEED".equals(target) && !terminal(distribution.getFeedStatus())) {
            distribution.setFeedStatus(FAILED);
            distribution.setFeedError(reason);
            touch(distribution);
            distributions.save(distribution);
            publishResult(command, target, FAILED, null, reason);
            log.warn("event=OUTING_{}_DISTRIBUTION_FAILED outingId={} reason={} correlationId={}", target, command.eventId(), reason, command.correlationId());
        }
        if ("STORY".equals(target) && !terminal(distribution.getStoryStatus())) {
            distribution.setStoryStatus(FAILED);
            distribution.setStoryError(reason);
            touch(distribution);
            distributions.save(distribution);
            publishResult(command, target, FAILED, null, reason);
            log.warn("event=OUTING_{}_DISTRIBUTION_FAILED outingId={} reason={} correlationId={}", target, command.eventId(), reason, command.correlationId());
        }
    }

    private EventSocialDistributionEntity distributionForUpdate(EventPublishedSocialCommand command) {
        return distributions.findByEventIdForUpdate(command.eventId()).orElseGet(() -> createDistribution(command));
    }

    private EventSocialDistributionEntity createDistribution(EventPublishedSocialCommand command) {
        EventSocialDistributionEntity distribution = new EventSocialDistributionEntity();
        distribution.setEventId(command.eventId());
        distribution.setSourceEventId(command.sourceEventId());
        distribution.setOrganizerUserId(command.organizerUserId());
        distribution.setFeedRequested(command.publishToFeed());
        distribution.setStoryRequested(command.publishToStory());
        distribution.setFeedStatus(command.publishToFeed() ? PENDING : NOT_REQUESTED);
        distribution.setStoryStatus(command.publishToStory() ? PENDING : NOT_REQUESTED);
        Instant now = Instant.now();
        distribution.setCreatedAt(now);
        distribution.setUpdatedAt(now);
        try {
            return distributions.saveAndFlush(distribution);
        } catch (DataIntegrityViolationException duplicate) {
            // A concurrent delivery owns the row. Rolling this transaction back
            // is safe; Kafka will retry and see its final target state.
            throw duplicate;
        }
    }

    /**
     * Les medias de l'evenement qui peuvent vraiment etre publies (F1.6).
     *
     * <p>L'ordre est celui de la galerie, couverture en premier -- c'est
     * {@code orderedMediaIds()} qui le garantit, y compris si le message place la
     * couverture ailleurs. Le cadre du carrousel se calcule sur le PREMIER media,
     * donc cette position n'est pas negociable.</p>
     *
     * <p>Chaque media passe le meme controle d'eligibilite que la couverture.
     * Celui qui le rate est ecarte en silence : journaliser son identifiant
     * n'apporterait rien et le journal ne doit porter aucune donnee de la
     * personne.</p>
     */
    private List<java.util.UUID> usableMedia(EventPublishedSocialCommand command) {
        List<java.util.UUID> usable = new java.util.ArrayList<>();
        for (java.util.UUID mediaId : command.orderedMediaIds()) {
            MediaEligibility eligibility = media.inspect(mediaId, command.organizerUserId());
            if (eligibility.usableForSocialContent()) {
                usable.add(eligibility.mediaId());
            }
        }
        return List.copyOf(usable);
    }

    private PostCommand postCommand(EventPublishedSocialCommand command, MediaEligibility cover) {
        return new PostCommand(
                command.socialCaption(),
                PostVisibility.PUBLIC,
                null,
                /*
                 * F1.6, seconde moitie de la preuve P5. La publication portait
                 * UNE seule image -- la couverture -- meme quand l'evenement en
                 * avait cinq. Elle porte maintenant TOUTE la galerie, dans
                 * l'ordre, couverture en premier, et le fil en fait un carrousel
                 * sans rien changer de plus : `MediaCarousel` rend une liste des
                 * qu'elle recoit plus d'un media.
                 *
                 * Chaque media est inspecte separement, comme la couverture
                 * l'etait : un media retire de media-service entre la creation de
                 * l'evenement et sa publication ne doit pas se retrouver sur une
                 * page publique. Un media refuse est SAUTE, il ne fait pas echouer
                 * la publication -- une galerie amoindrie vaut mieux qu'un
                 * evenement absent du fil.
                 */
                usableMedia(command),
                Set.of(),
                PostReferenceType.EVENT,
                command.eventId().toString(),
                command.countryCode(),
                null,
                null,
                null,
                null,
                null,
                null,
                command.languageCode(),
                null,
                null,
                // T2-C 2.4 : c'est ce qui permet a la carte du fil de porter
                // « Acceder au groupe » pour une sortie et « Voir l'evenement »
                // pour un evenement. Les deux partagent le meme referenceType.
                command.activityKind());
    }

    private GeographicFields geography(EventPublishedSocialCommand command) {
        if (command.countryCode() == null || command.countryCode().isBlank()) {
            return null;
        }
        GeographicFields geography = new GeographicFields(command.countryCode());
        geography.setLanguageCode(command.languageCode());
        return geography;
    }

    private boolean terminal(String status) {
        return PUBLISHED.equals(status) || SKIPPED_NO_MEDIA.equals(status) || SKIPPED_PRIVATE_EVENT.equals(status);
    }

    private void touch(EventSocialDistributionEntity distribution) {
        distribution.setUpdatedAt(Instant.now());
    }

    private void publishResult(EventPublishedSocialCommand command, String target, String status, UUID contentId, String reason) {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("eventId", command.eventId().toString());
        payload.put("sourceEventId", command.sourceEventId().toString());
        payload.put("target", target);
        payload.put("status", status);
        if (contentId != null) payload.put("contentId", contentId.toString());
        if (reason != null) payload.put("reason", reason);
        outbox.append(
                "content.event_social.distribution.updated",
                command.eventId().toString(),
                command.organizerUserId(),
                command.correlationId(),
                payload);
        log.debug("Event social distribution result: eventId={}, sourceEventId={}, target={}, status={}, contentId={}",
                command.eventId(), command.sourceEventId(), target, status, contentId);
    }

    private String reason(RuntimeException failure) {
        if (failure instanceof ContentException contentFailure) {
            return contentFailure.getCode();
        }
        return "CONTENT_DISTRIBUTION_FAILED";
    }
}
