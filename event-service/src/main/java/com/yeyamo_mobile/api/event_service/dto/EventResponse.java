package com.yeyamo_mobile.api.event_service.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.yeyamo_mobile.api.event_service.enums.ActivityKind;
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
        String locationPlaceId,
        /**
         * Sortie ou evenement (T2-C 2.2). Ajout de champ OPTIONNEL, en fin de
         * record : aucun champ existant ne bouge.
         *
         * <p>C'est ce que l'application lit pour decider son bouton principal :
         * « Participer » pour une sortie, « Obtenir un billet » ou « Reserver »
         * pour un evenement. Jamais nul -- {@code Event.activityKind()} retombe
         * sur la regle de classement pour une activite d'avant T2-C.</p>
         */
        ActivityKind activityKind,
        /**
         * L'activite est-elle terminee (T2-C 5.1) ? Ajouts de champs OPTIONNELS.
         *
         * <p>Calcules par {@code Event.isClosed()} / {@code Event.closedAt()}, la
         * seule ecriture de la regle. {@code closedAt} est la date de FIN, pas
         * celle ou le serveur l'a constate -- il ne la constate jamais, il la
         * calcule a chaque lecture.</p>
         */
        boolean closed,
        Instant closedAt,
        /**
         * La NATURE de la couverture : {@code IMAGE}, {@code VIDEO} ou nul (F2.2).
         *
         * <p>Ajout de champ OPTIONNEL, en fin de record : aucun champ existant ne
         * bouge. Nul sur un evenement d'avant F2.2, ou que le rattrapage n'a pas
         * encore atteint -- l'application n'affiche alors aucun badge de lecture,
         * ce qui est le comportement d'avant.</p>
         *
         * <p>C'est ce champ qui evite une requete a media-service PAR CARTE
         * affichee dans Explorer, rien que pour savoir s'il faut un badge.</p>
         */
        String coverMediaType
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
                event.getLocationPlaceId(),
                event.activityKind(),
                event.isClosed(),
                event.closedAt(),
                event.getCoverMediaType()
        );
    }
}
