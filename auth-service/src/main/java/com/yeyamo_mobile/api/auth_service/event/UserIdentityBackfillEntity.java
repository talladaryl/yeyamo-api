package com.yeyamo_mobile.api.auth_service.event;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Marque qu'un rattrapage d'identite a deja ete publie (T2-A 1.4). */
@Entity
@Table(name = "user_identity_backfills")
public class UserIdentityBackfillEntity {
    @Id private String id;
    @Column(name = "accounts_published", nullable = false) private int accountsPublished;
    @Column(name = "completed_at", nullable = false) private Instant completedAt;

    protected UserIdentityBackfillEntity() {}

    public UserIdentityBackfillEntity(String id, int accountsPublished, Instant completedAt) {
        this.id = id;
        this.accountsPublished = accountsPublished;
        this.completedAt = completedAt;
    }

    public String getId() { return id; }
    public int getAccountsPublished() { return accountsPublished; }
    public Instant getCompletedAt() { return completedAt; }
}
