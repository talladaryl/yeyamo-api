package com.yeyamo_mobile.api.feed_service.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Une paire bloquee, connue localement (H1.2).
 *
 * <p>Le dernier echelon de repli du fil : quand la route interne de user-service
 * ne repond plus et que le cache est vide, ce sont ces paires qui continuent de
 * fermer le fil. Le blocage ferme dans les deux sens, donc une ligne par paire.</p>
 */
@Entity
@Table(name = "feed_blocked_authors",
        uniqueConstraints = @UniqueConstraint(name = "uk_feed_blocked_author",
                columnNames = {"blocker_id", "blocked_id"}))
public class BlockedAuthorEntity {
    @Id UUID id;
    @Column(name = "blocker_id", nullable = false, length = 120) String blockerId;
    @Column(name = "blocked_id", nullable = false, length = 120) String blockedId;
    @Column(name = "created_at", nullable = false) Instant createdAt;

    protected BlockedAuthorEntity() { }

    BlockedAuthorEntity(String blockerId, String blockedId) {
        this.id = UUID.randomUUID();
        this.blockerId = blockerId;
        this.blockedId = blockedId;
        this.createdAt = Instant.now();
    }
}
