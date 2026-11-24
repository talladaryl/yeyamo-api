package com.yeyamo_mobile.api.culture_service.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Une ligne de {@code culture_deactivated_authors} (migration V7). */
@Entity
@Table(name = "culture_deactivated_authors")
public class CultureDeactivatedAuthor {

    @Id
    @Column(name = "user_id")
    private String userId;

    @Column(nullable = false)
    private boolean masked;

    @Column(nullable = false)
    private boolean erased;

    @Column(name = "last_event_at")
    private Instant lastEventAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected CultureDeactivatedAuthor() {
    }

    public CultureDeactivatedAuthor(String userId, boolean masked, boolean erased, Instant lastEventAt) {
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

    /** Cet evenement doit-il etre applique ? */
    public boolean accepts(Instant occurredAt) {
        if (erased) return false;
        return occurredAt == null || lastEventAt == null || !occurredAt.isBefore(lastEventAt);
    }
}
