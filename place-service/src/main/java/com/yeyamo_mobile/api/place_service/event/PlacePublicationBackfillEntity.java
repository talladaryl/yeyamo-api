package com.yeyamo_mobile.api.place_service.event;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Marque qu'un rattrapage de publication a deja ete joue (T2-B 1.6). */
@Entity
@Table(name = "place_publication_backfills")
public class PlacePublicationBackfillEntity {
    @Id private String id;
    @Column(name = "places_published", nullable = false) private int placesPublished;
    @Column(name = "completed_at", nullable = false) private Instant completedAt;

    protected PlacePublicationBackfillEntity() {}

    public PlacePublicationBackfillEntity(String id, int placesPublished, Instant completedAt) {
        this.id = id;
        this.placesPublished = placesPublished;
        this.completedAt = completedAt;
    }

    public String getId() { return id; }
    public int getPlacesPublished() { return placesPublished; }
    public Instant getCompletedAt() { return completedAt; }
}
