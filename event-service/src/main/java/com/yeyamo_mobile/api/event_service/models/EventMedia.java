package com.yeyamo_mobile.api.event_service.models;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Une image de la galerie d'un evenement. La position 0 est la couverture. */
@Entity
@Table(name = "event_media")
public class EventMedia {

    /** Nombre maximal d'images pour un evenement de partenaire. */
    public static final int MAXIMUM = 5;

    @Id private UUID id;
    @Column(name = "event_id", nullable = false) private UUID eventId;
    @Column(name = "media_id", nullable = false) private UUID mediaId;
    @Column(nullable = false) private int position;
    @Column(name = "created_at", nullable = false) private Instant createdAt;

    protected EventMedia() {}

    public EventMedia(UUID eventId, UUID mediaId, int position) {
        this.id = UUID.randomUUID();
        this.eventId = eventId;
        this.mediaId = mediaId;
        this.position = position;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getEventId() { return eventId; }
    public UUID getMediaId() { return mediaId; }
    public int getPosition() { return position; }
    public Instant getCreatedAt() { return createdAt; }
}
