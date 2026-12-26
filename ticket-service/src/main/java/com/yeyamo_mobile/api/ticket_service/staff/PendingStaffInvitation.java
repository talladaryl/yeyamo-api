package com.yeyamo_mobile.api.ticket_service.staff;

import java.time.Instant;
import java.util.UUID;

import com.yeyamo_mobile.api.ticket_service.domain.model.StaffRole;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Une invitation d'equipe en attente d'un compte (T2-D 5.1).
 *
 * <p>Elle ne porte PAS l'adresse, seulement son empreinte
 * ({@link InvitedEmail}) : la comparaison a la creation d'un compte marche a
 * l'identique, et une copie de la table ne donne aucune liste d'adresses.</p>
 */
@Entity
@Table(name = "pending_staff_invitations",
        uniqueConstraints = @UniqueConstraint(name = "uk_pending_staff_invitation",
                columnNames = {"event_id", "email_hash"}))
public class PendingStaffInvitation {

    /** Ce qu'une invitation peut devenir. */
    public enum Status {
        /** En attente d'un compte portant cette adresse. */
        PENDING,
        /** Devenue une affectation d'equipe. */
        CONSUMED,
        /** L'evenement est passe : elle ne deviendra plus rien. */
        EXPIRED
    }

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false, length = 60)
    private String eventId;

    @Column(name = "email_hash", nullable = false, length = 64)
    private String emailHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private StaffRole role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "partner_id", nullable = false, length = 60)
    private String partnerId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "consumed_auth_user_id", length = 120)
    private String consumedAuthUserId;

    protected PendingStaffInvitation() {
    }

    public PendingStaffInvitation(String eventId, String emailHash, StaffRole role, String partnerId,
            Instant expiresAt) {
        this.id = UUID.randomUUID();
        this.eventId = eventId;
        this.emailHash = emailHash;
        this.role = role;
        this.partnerId = partnerId;
        this.expiresAt = expiresAt;
        this.status = Status.PENDING;
        this.createdAt = Instant.now();
    }

    /**
     * Si cette invitation peut encore devenir une affectation.
     *
     * <p>L'expiration est une comparaison de dates a la LECTURE, et non une tache
     * planifiee : une invitation dont l'evenement est passe ne donne plus rien,
     * meme si sa ligne dit encore {@code PENDING}.</p>
     */
    public boolean usableAt(Instant moment) {
        return status == Status.PENDING && expiresAt != null && expiresAt.isAfter(moment);
    }

    /** Devenue une affectation. Idempotent : une invitation deja consommee ne bouge plus. */
    public boolean consume(String authUserId, Instant moment) {
        if (status != Status.PENDING) {
            return false;
        }
        status = Status.CONSUMED;
        consumedAuthUserId = authUserId;
        consumedAt = moment;
        return true;
    }

    /** L'evenement est passe : elle ne deviendra plus rien. */
    public void expire() {
        if (status == Status.PENDING) {
            status = Status.EXPIRED;
        }
    }

    /** Une invitation renouvelee pour la meme paire : la date d'expiration suit l'evenement. */
    public void renew(StaffRole newRole, String newPartnerId, Instant newExpiresAt) {
        if (status != Status.PENDING) {
            return;
        }
        this.role = newRole;
        this.partnerId = newPartnerId;
        this.expiresAt = newExpiresAt;
    }

    public UUID getId() { return id; }
    public String getEventId() { return eventId; }
    public String getEmailHash() { return emailHash; }
    public StaffRole getRole() { return role; }
    public Status getStatus() { return status; }
    public String getPartnerId() { return partnerId; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getConsumedAt() { return consumedAt; }
    public String getConsumedAuthUserId() { return consumedAuthUserId; }
}
