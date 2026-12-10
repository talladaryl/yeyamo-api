package com.yeyamo_mobile.api.event_service.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.OrganizerType;
import com.yeyamo_mobile.api.event_service.enums.ProposedPlaceStatus;
import com.yeyamo_mobile.api.event_service.models.Event;

/**
 * Le detail d'un evenement.
 *
 * <p>Les cinq derniers champs servent l'ecran du partenaire : il doit savoir que
 * l'evenement est le sien ({@code organizerType}, {@code partnerId}), ou en est le
 * lieu qu'il a signale ({@code proposedPlaceStatus} : {@code PENDING} affiche
 * &laquo; Lieu en cours de verification &raquo;), et quelles images composent la
 * galerie, dans l'ordre ({@code mediaIds}, position 0 = couverture).</p>
 */
public record EventResponse(
        UUID id,
        UUID placeId,
        String ownerUserId,
        String locationName,
        String locationAddress,
        Double locationLatitude,
        Double locationLongitude,
        String visibility,
        boolean allowUninvitedParticipants,
        boolean commentsParticipantsOnly,
        boolean showParticipants,
        boolean sharingEnabled,
        String title,
        String description,
        Instant startAt,
        Instant endAt,
        EventStatus status,
        Integer capacity,
        Integer registeredCount,
        Instant createdAt,
        Instant updatedAt,
        UUID coverMediaId,
        SocialDistributionResponse socialDistribution,
        OrganizerType organizerType,
        UUID partnerId,
        String countryCode,
        ProposedPlaceStatus proposedPlaceStatus,
        List<UUID> mediaIds,
        /** Reference du lieu choisi dans la recherche d'adresse, pour une remodification. */
        String locationPlaceId
) {
    /** Sans la galerie : les reponses qui n'en ont pas besoin ne la lisent pas. */
    public static EventResponse from(Event event) {
        return from(event, List.of());
    }

    public static EventResponse from(Event event, List<UUID> mediaIds) {
        return new EventResponse(
                event.getId(),
                event.getPlaceId(),
                event.getOwnerUserId(),
                event.getLocationName(),
                event.getLocationAddress(),
                event.getLocationLatitude(),
                event.getLocationLongitude(),
                event.getVisibility().name(),
                event.isAllowUninvitedParticipants(),
                event.isCommentsParticipantsOnly(),
                event.isShowParticipants(),
                event.isSharingEnabled(),
                event.getTitle(),
                event.getDescription(),
                event.getStartAt(),
                event.getEndAt(),
                event.getStatus(),
                event.getCapacity(),
                event.getRegisteredCount(),
                event.getCreatedAt(),
                event.getUpdatedAt(),
                event.getCoverMediaId(),
                new SocialDistributionResponse(
                        event.isPublishToFeed(),
                        event.isPublishToStory(),
                        event.getFeedDistributionStatus(),
                        event.getStoryDistributionStatus(),
                        event.getFeedPostId(),
                        event.getStoryId(),
                        event.getFeedDistributionReason(),
                        event.getStoryDistributionReason()),
                event.getOrganizerType(),
                event.getPartnerId(),
                event.getGeography() == null ? null : event.getGeography().getCountryCode(),
                event.getProposedPlaceStatus(),
                mediaIds == null ? List.of() : mediaIds,
                event.getLocationPlaceId()
        );
    }
}
