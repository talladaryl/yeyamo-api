package com.yeyamo_mobile.api.discovery_service.infrastructure.backfill;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Marque qu'un rattrapage de la projection de decouverte a deja ete joue (3b.2). */
@Entity
@Table(name = "discovery_backfills")
public class DiscoveryBackfillEntity {
    @Id private String id;
    @Column(name = "rows_filled", nullable = false) private int rowsFilled;
    @Column(name = "completed_at", nullable = false) private Instant completedAt;

    protected DiscoveryBackfillEntity() {}

    public DiscoveryBackfillEntity(String id, int rowsFilled, Instant completedAt) {
        this.id = id;
        this.rowsFilled = rowsFilled;
        this.completedAt = completedAt;
    }

    public String getId() { return id; }
    public int getRowsFilled() { return rowsFilled; }
    public Instant getCompletedAt() { return completedAt; }
}
