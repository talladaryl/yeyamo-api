package com.yeyamo_mobile.api.content_service.application;

import java.time.Instant;
import java.util.UUID;

/** Validated command derived from a real event-service `event.published` event. */
public record EventPublishedSocialCommand(
        UUID sourceEventId,
        UUID eventId,
        String organizerUserId,
        String title,
        String description,
        Instant startAt,
        Instant endAt,
        boolean publicEvent,
        UUID coverMediaId,
        boolean publishToFeed,
        boolean publishToStory,
        String countryCode,
        String languageCode,
        String correlationId,
        /**
         * {@code OUTING} ou {@code EVENT}, tel qu'event-service le pose depuis T2-C.
         *
         * <p>Nul pour un message anterieur : la publication garde alors le libelle
         * d'avant, « Voir l'evenement ». Aucune regression.</p>
         */
        String activityKind) {

    /** Forme sans le type d'activite, pour les appelants d'avant T2-C. */
    public EventPublishedSocialCommand(UUID sourceEventId, UUID eventId, String organizerUserId, String title,
            String description, Instant startAt, Instant endAt, boolean publicEvent, UUID coverMediaId,
            boolean publishToFeed, boolean publishToStory, String countryCode, String languageCode,
            String correlationId) {
        this(sourceEventId, eventId, organizerUserId, title, description, startAt, endAt, publicEvent,
                coverMediaId, publishToFeed, publishToStory, countryCode, languageCode, correlationId, null);
    }

    public boolean hasRequestedTarget() {
        return publishToFeed || publishToStory;
    }

    public String socialCaption() {
        if (description != null && !description.isBlank()) {
            return description.trim();
        }
        return title == null ? null : title.trim();
    }
}
