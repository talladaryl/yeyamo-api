package com.yeyamo_mobile.api.interaction_service.infrastructure.persistence;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Une ligne de {@code interaction_deactivated_authors} (migration V9). */
@Entity
@Table(name = "interaction_deactivated_authors")
public class DeactivatedAuthorEntity {

    @Id
    @Column(name = "author_id", length = 120)
    private String authorId;

    @Column(nullable = false)
    private boolean masked;

    @Column(nullable = false)
    private boolean erased;

    @Column(name = "last_event_at")
    private Instant lastEventAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected DeactivatedAuthorEntity() {
    }

    public DeactivatedAuthorEntity(String authorId, boolean masked, boolean erased, Instant lastEventAt) {
        this.authorId = authorId;
        this.masked = masked;
        this.erased = erased;
        this.lastEventAt = lastEventAt;
        this.createdAt = Instant.now();
    }

    public String getAuthorId() {
        return authorId;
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
}
