package com.yeyamo_mobile.api.partner_service.infrastructure.messaging;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Marque qu'un rattrapage d'etat de statut a deja ete publie. */
@Entity
@Table(name = "partner_status_backfills")
public class PartnerStatusBackfillEntity {
    @Id private String id;
    @Column(name = "partners_published", nullable = false) private int partnersPublished;
    @Column(name = "completed_at", nullable = false) private Instant completedAt;

    protected PartnerStatusBackfillEntity() {}

    public PartnerStatusBackfillEntity(String id, int partnersPublished, Instant completedAt) {
        this.id = id;
        this.partnersPublished = partnersPublished;
        this.completedAt = completedAt;
    }

    public String getId() { return id; }
    public int getPartnersPublished() { return partnersPublished; }
    public Instant getCompletedAt() { return completedAt; }
}
