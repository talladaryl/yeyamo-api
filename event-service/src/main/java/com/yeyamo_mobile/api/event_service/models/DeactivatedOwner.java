package com.yeyamo_mobile.api.event_service.models;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Une ligne de {@code event_deactivated_owners} (migration V11). */
@Entity
@Table(name = "event_deactivated_owners")
public class DeactivatedOwner {

    @Id
    @Column(name = "user_id", length = 120)
    private String userId;

    @Column(nullable = false)
    private boolean masked;

    @Column(nullable = false)
    private boolean erased;

    @Column(name = "last_event_at")
    private Instant lastEventAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected DeactivatedOwner() {
    }

    public DeactivatedOwner(String userId, boolean masked, boolean erased, Instant lastEventAt) {
        this.userId = userId;
        this.masked = masked;
        this.erased = erased;
        this.lastEventAt = lastEventAt;
        this.createdAt = Instant.now();
    }

    public String getUserId() {
        return userId;
    }

    public boolean isMasked() {
        return masked;
    }

    public void setMasked(boolean value) {
        this.masked = value;
    }

    public boolean isErased() {
        return erased;
    }

    public void setErased(boolean value) {
        this.erased = value;
    }

    public Instant getLastEventAt() {
        return lastEventAt;
    }

    public void setLastEventAt(Instant value) {
        this.lastEventAt = value;
    }

    public AccountLifecycleState toState() {
        return new AccountLifecycleState(masked, erased, lastEventAt);
    }
}
