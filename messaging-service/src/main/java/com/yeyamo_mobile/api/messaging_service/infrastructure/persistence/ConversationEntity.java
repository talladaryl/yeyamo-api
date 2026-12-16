package com.yeyamo_mobile.api.messaging_service.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.*;
import com.yeyamo_mobile.api.messaging_service.domain.ConversationType;
import com.yeyamo_mobile.api.messaging_service.domain.SendPolicy;

@Entity
@Table(name = "conversations")
public class ConversationEntity {
    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 30)
    private ConversationType type;

    @Column(name = "title", length = 120)
    private String title;

    @Column(name = "owner_id", nullable = false, length = 120)
    private String ownerId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "last_message_id")
    private UUID lastMessageId;

    @Column(name = "last_message_preview", columnDefinition = "TEXT")
    private String lastMessagePreview;

    @Column(name = "last_message_at")
    private Instant lastMessageAt;

    /**
     * Le groupe que tout le monde a quitte (C6c G1, migration V5).
     *
     * <p>Nul tant qu'il reste au moins un membre actif. Rien n'est supprime : les
     * messages restent, mais plus personne n'etant membre, plus personne ne les
     * lit -- toutes les lectures passent par une appartenance ACTIVE.</p>
     */
    @Column(name = "archived_at")
    private Instant archivedAt;

    /**
     * Qui peut ecrire ici (C6c G3, migration V6).
     *
     * <p>{@code ALL_MEMBERS} par defaut : aucune conversation existante ne change
     * de comportement.</p>
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "send_policy", nullable = false, length = 20)
    private SendPolicy sendPolicy = SendPolicy.ALL_MEMBERS;

    public ConversationEntity() {}

    public static ConversationEntity create(ConversationType type, String title, String owner) {
        var c = new ConversationEntity();
        c.id = UUID.randomUUID();
        c.type = type;
        c.title = title;
        c.ownerId = owner;
        c.createdAt = Instant.now();
        c.updatedAt = c.createdAt;
        return c;
    }

    public void message(UUID id, String preview, Instant at) {
        this.lastMessageId = id;
        this.lastMessagePreview = preview;
        this.lastMessageAt = at;
        this.updatedAt = at;
    }

    /** Change qui peut ecrire (C6c G3). */
    public void sendPolicy(SendPolicy policy) {
        this.sendPolicy = policy == null ? SendPolicy.ALL_MEMBERS : policy;
        this.updatedAt = Instant.now();
    }

    /** Transfere la propriete du groupe (C6c G1 : le createur qui part). */
    public void transferOwnership(String newOwnerId) {
        this.ownerId = newOwnerId;
        this.updatedAt = Instant.now();
    }

    /** Archive le groupe : plus aucun membre actif. Rejouable. */
    public void archive() {
        if (this.archivedAt == null) this.archivedAt = Instant.now();
        this.updatedAt = Instant.now();
    }

    public void rename(String title) {
        this.title = title;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public ConversationType getType() { return type; }
    public String getTitle() { return title; }
    public String getOwnerId() { return ownerId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public UUID getLastMessageId() { return lastMessageId; }
    public String getLastMessagePreview() { return lastMessagePreview; }
    public Instant getLastMessageAt() { return lastMessageAt; }
    public Instant getArchivedAt() { return archivedAt; }
    public SendPolicy getSendPolicy() { return sendPolicy == null ? SendPolicy.ALL_MEMBERS : sendPolicy; }
}
