package com.yeyamo_mobile.api.content_service.infrastructure.persistence;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Une ligne de {@code content_deactivated_authors} (migration V11). */
@Entity
@Table(name = "content_deactivated_authors")
public class DeactivatedAuthorEntity {

    @Id
    @Column(name = "author_id", length = 100)
    private String authorId;

    @Column(name = "deactivated_at", nullable = false)
    private Instant deactivatedAt;

    protected DeactivatedAuthorEntity() {
    }

    public DeactivatedAuthorEntity(String authorId) {
        this.authorId = authorId;
        this.deactivatedAt = Instant.now();
    }

    public String getAuthorId() {
        return authorId;
    }

    public Instant getDeactivatedAt() {
        return deactivatedAt;
    }
}
