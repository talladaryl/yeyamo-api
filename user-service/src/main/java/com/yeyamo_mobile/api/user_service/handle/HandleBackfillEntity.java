package com.yeyamo_mobile.api.user_service.handle;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** La trace du rattrapage d'identifiants, pour qu'il ne se rejoue jamais (T2-D 1.2). */
@Entity
@Table(name = "user_handle_backfills")
public class HandleBackfillEntity {
    @Id private String id;
    @Column(name = "handles_assigned", nullable = false) private int handlesAssigned;
    @Column(name = "completed_at", nullable = false) private Instant completedAt;

    protected HandleBackfillEntity() {}

    public HandleBackfillEntity(String id, int handlesAssigned, Instant completedAt) {
        this.id = id;
        this.handlesAssigned = handlesAssigned;
        this.completedAt = completedAt;
    }

    public String getId() { return id; }
    public int getHandlesAssigned() { return handlesAssigned; }
    public Instant getCompletedAt() { return completedAt; }
}
