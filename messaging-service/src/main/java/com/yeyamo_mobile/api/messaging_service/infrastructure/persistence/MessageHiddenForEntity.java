package com.yeyamo_mobile.api.messaging_service.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/**
 * « Supprimer pour moi » : le message n'est plus servi A CETTE PERSONNE
 * (C6c G4, migration V6).
 *
 * <p>L'inverse de {@code messages.deleted_at}, qui efface le contenu pour tout
 * le monde. Ici le message reste intact : seule sa remise change.</p>
 */
@Entity
@Table(name = "message_hidden_for")
@IdClass(MessageHiddenForId.class)
public class MessageHiddenForEntity {

    @Id
    @Column(name = "message_id", nullable = false)
    private UUID messageId;

    @Id
    @Column(name = "user_id", nullable = false, length = 120)
    private String userId;

    @Column(name = "hidden_at", nullable = false)
    private Instant hiddenAt;

    protected MessageHiddenForEntity() {}

    public static MessageHiddenForEntity of(UUID messageId, String userId) {
        MessageHiddenForEntity entity = new MessageHiddenForEntity();
        entity.messageId = messageId;
        entity.userId = userId;
        entity.hiddenAt = Instant.now();
        return entity;
    }

    public UUID getMessageId() { return messageId; }
    public String getUserId() { return userId; }
    public Instant getHiddenAt() { return hiddenAt; }
}
