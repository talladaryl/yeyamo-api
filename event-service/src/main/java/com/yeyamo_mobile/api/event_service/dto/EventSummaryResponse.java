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
        UUID coverMediaId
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
                event.getCoverMediaId()
        );
    }
}
