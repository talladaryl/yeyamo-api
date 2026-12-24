package com.yeyamo_mobile.api.event_service.event;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** La trace d'un rattrapage de publication, pour qu'il ne se rejoue jamais (T2-C 7.3). */
@Entity
@Table(name = "event_publication_backfills")
public class EventPublicationBackfillEntity {
    @Id private String id;
    @Column(name = "events_republished", nullable = false) private int eventsRepublished;
    @Column(name = "completed_at", nullable = false) private Instant completedAt;

    protected EventPublicationBackfillEntity() {}

    public EventPublicationBackfillEntity(String id, int eventsRepublished, Instant completedAt) {
        this.id = id;
        this.eventsRepublished = eventsRepublished;
        this.completedAt = completedAt;
    }

    public String getId() { return id; }
    public int getEventsRepublished() { return eventsRepublished; }
    public Instant getCompletedAt() { return completedAt; }
}
