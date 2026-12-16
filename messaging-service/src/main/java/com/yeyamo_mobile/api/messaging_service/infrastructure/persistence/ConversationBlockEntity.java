package com.yeyamo_mobile.api.messaging_service.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/**
 * Un compte bloque DANS une conversation (C6c G2, migration V5).
 *
 * <p>Independant du blocage entre comptes de user-service : bloquer quelqu'un
 * dans un groupe ne dit rien de la relation entre les deux comptes ailleurs dans
 * le produit, et reciproquement. Les deux listes ne se consultent jamais l'une
 * l'autre.</p>
 *
 * <p>Meme cle composite que {@link ConversationMemberEntity}, par
 * {@code @IdClass} : c'est la forme deja en service dans ce module.</p>
 */
@Entity
@Table(name = "conversation_blocks")
@IdClass(ConversationMemberId.class)
public class ConversationBlockEntity {

    @Id
    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @Id
    @Column(name = "user_id", nullable = false, length = 120)
    private String userId;

    /** Qui a bloque : lever un blocage est un acte d'administration du groupe. */
    @Column(name = "blocked_by", nullable = false, length = 120)
    private String blockedBy;

    @Column(name = "blocked_at", nullable = false)
    private Instant blockedAt;

    protected ConversationBlockEntity() {}

    public static ConversationBlockEntity of(UUID conversationId, String userId, String blockedBy) {
        ConversationBlockEntity entity = new ConversationBlockEntity();
        entity.conversationId = conversationId;
        entity.userId = userId;
        entity.blockedBy = blockedBy;
        entity.blockedAt = Instant.now();
        return entity;
    }

    public UUID getConversationId() { return conversationId; }
    public String getUserId() { return userId; }
    public String getBlockedBy() { return blockedBy; }
    public Instant getBlockedAt() { return blockedAt; }
}
