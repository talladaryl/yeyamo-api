package com.yeyamo_mobile.api.recommendation_service.infrastructure.backfill;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Marque qu'un rattrapage de la projection de recommandation a deja ete joue (F5 a). */
@Entity
@Table(name = "recommendation_backfills")
public class RecommendationBackfillEntity {
    @Id private String id;
    @Column(name = "rows_filled", nullable = false) private int rowsFilled;
    @Column(name = "completed_at", nullable = false) private Instant completedAt;

    protected RecommendationBackfillEntity() {}

    public RecommendationBackfillEntity(String id, int rowsFilled, Instant completedAt) {
        this.id = id;
        this.rowsFilled = rowsFilled;
        this.completedAt = completedAt;
    }

    public String getId() { return id; }
    public int getRowsFilled() { return rowsFilled; }
    public Instant getCompletedAt() { return completedAt; }
}
