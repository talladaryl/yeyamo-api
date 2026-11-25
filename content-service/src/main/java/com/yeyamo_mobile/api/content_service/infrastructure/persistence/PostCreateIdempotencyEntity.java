package com.yeyamo_mobile.api.content_service.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Trace d'une creation de publication, pour qu'un nouvel essai ne la redouble pas.
 *
 * <p>Meme forme que {@link StoryCreateIdempotencyEntity}, pour la meme raison : la
 * reponse d'un {@code POST} peut se perdre apres que le serveur a ecrit. Sans cette
 * trace, le nouvel essai qui suit cree une seconde publication.</p>
 */
@Entity
@Table(name = "post_create_idempotency", uniqueConstraints =
        @UniqueConstraint(name = "uk_post_create_idempotency_author_key",
                columnNames = { "author_id", "idempotency_key" }))
public class PostCreateIdempotencyEntity {
    @Id private UUID id;
    @Column(name = "author_id", nullable = false, length = 100) private String authorId;
    @Column(name = "idempotency_key", nullable = false, length = 160) private String idempotencyKey;
    @Column(name = "post_id", nullable = false) private UUID postId;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;

    public static PostCreateIdempotencyEntity of(String authorId, String idempotencyKey, UUID postId) {
        PostCreateIdempotencyEntity value = new PostCreateIdempotencyEntity();
        value.id = UUID.randomUUID();
        value.authorId = authorId;
        value.idempotencyKey = idempotencyKey;
        value.postId = postId;
        value.createdAt = Instant.now();
        return value;
    }

    public UUID getPostId() { return postId; }

    public Instant getCreatedAt() { return createdAt; }
}
