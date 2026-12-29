package com.yeyamo_mobile.api.event_service.dto;

import java.time.Instant;
import java.util.UUID;

import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.models.Event;

public record EventSummaryResponse(
        UUID id,
        UUID placeId,
        String locationName,
        String visibility,
        String title,
        Instant startAt,
        Instant endAt,
        EventStatus status,
        Integer capacity,
        Integer registeredCount,
        /**
         * Cover media of the event, {@code null} when it has none.
         *
         * <p>Added last so the canonical constructor keeps the arity every
         * existing caller uses up to this point, and appended rather than
         * inserted so no positional call silently shifts. Lists of events had
         * no media field at all, which left Explorer unable to show the preview
         * the profile already shows (RAPPORT_14 §8.3).</p>
         */
        UUID coverMediaId,
        /**
         * Sortie ou evenement (T2-C 2.2 et 2.4).
         *
         * <p>Ajoute en dernier, comme {@code coverMediaId} avant lui : aucun
         * appel positionnel existant ne se decale. Les listes et le fil en ont
         * besoin pour porter le bon libelle -- « Accéder au groupe » pour une
         * sortie, « Voir l'événement » pour un evenement -- sans avoir a charger
         * le detail de chaque activite.</p>
         */
        com.yeyamo_mobile.api.event_service.enums.ActivityKind activityKind,
        /** Terminee ou non, et depuis quand (T2-C 5.1). Ajouts OPTIONNELS. */
        boolean closed,
        Instant closedAt,
        /**
         * La nature de la couverture : {@code IMAGE}, {@code VIDEO} ou nul (F2.2).
         *
         * <p>C'est CE resume que lisent les listes d'Explorer et « Evenements a
         * venir ». Sans ce champ, une carte ne peut pas savoir s'il faut poser le
         * badge de lecture, et le decouvrir demanderait une requete a
         * media-service par carte affichee. Ajout en dernier : aucun appel
         * positionnel existant ne se decale.</p>
         */
        String coverMediaType
) {
    public static EventSummaryResponse from(Event event) {
        return new EventSummaryResponse(
                event.getId(),
                event.getPlaceId(),
                event.getLocationName(),
                event.getVisibility().name(),
                event.getTitle(),
                event.getStartAt(),
                event.getEndAt(),
                event.getStatus(),
                event.getCapacity(),
                event.getRegisteredCount(),
                event.getCoverMediaId(),
                event.activityKind(),
                event.isClosed(),
                event.closedAt(),
                event.getCoverMediaType()
        );
    }
}
