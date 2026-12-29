package com.yeyamo_mobile.api.event_service.event;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * La trace du rattrapage des types de couverture (F2.2).
 *
 * <p>Elle n'est ecrite que lorsque le rattrapage a VRAIMENT fini -- plus aucun
 * evenement en attente. Tant qu'il en reste, aucune ligne : le rattrapage
 * reessaie donc tout seul au demarrage suivant, ce que le cahier demande.</p>
 *
 * <p>{@code eventsPending} garde le compte du dernier passage, pour qu'un relevé
 * en base dise d'un coup d'oeil s'il reste du travail.</p>
 */
@Entity
@Table(name = "event_cover_type_backfills")
public class EventCoverTypeBackfillEntity {

    @Id
    private String id;

    @Column(name = "events_resolved", nullable = false)
    private int eventsResolved;

    @Column(name = "events_pending", nullable = false)
    private int eventsPending;

    @Column(name = "completed_at", nullable = false)
    private Instant completedAt;

    protected EventCoverTypeBackfillEntity() {
    }

    public EventCoverTypeBackfillEntity(String id, int eventsResolved, int eventsPending, Instant completedAt) {
        this.id = id;
        this.eventsResolved = eventsResolved;
        this.eventsPending = eventsPending;
        this.completedAt = completedAt;
    }

    public String getId() {
        return id;
    }

    public int getEventsResolved() {
        return eventsResolved;
    }

    public int getEventsPending() {
        return eventsPending;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
