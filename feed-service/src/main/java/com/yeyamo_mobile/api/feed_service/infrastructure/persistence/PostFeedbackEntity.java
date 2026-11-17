package com.yeyamo_mobile.api.feed_service.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import com.yeyamo_mobile.api.feed_service.domain.model.PostFeedbackSignal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** Une ligne de {@code feed_post_feedback} (migration V9). */
@Entity
@Table(name = "feed_post_feedback",
        uniqueConstraints = @UniqueConstraint(name = "uk_feed_post_feedback", columnNames = {"viewer_id", "post_id"}))
public class PostFeedbackEntity {
    @Id UUID id;
    @Column(name = "viewer_id", nullable = false, length = 120) String viewerId;
    @Column(name = "post_id", nullable = false) UUID postId;
    /** Colonne feedback_signal : SIGNAL est un mot reserve SQL. */
    @Enumerated(EnumType.STRING) @Column(name = "feedback_signal", nullable = false, length = 20)
    PostFeedbackSignal signal;
    @Column(name = "created_at", nullable = false) Instant createdAt;
    @Column(name = "updated_at", nullable = false) Instant updatedAt;

    protected PostFeedbackEntity() { }

    PostFeedbackEntity(String viewerId, UUID postId, PostFeedbackSignal signal) {
        this.id = UUID.randomUUID();
        this.viewerId = viewerId;
        this.postId = postId;
        this.signal = signal;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    /** Le dernier avis gagne : la ligne est reecrite, pas dupliquee. */
    void replaceSignal(PostFeedbackSignal next) {
        this.signal = next;
        this.updatedAt = Instant.now();
    }
}
