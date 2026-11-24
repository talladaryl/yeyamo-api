package com.yeyamo_mobile.api.ticket_service.staff;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Une recherche de compte par adresse e-mail, comptee pour limiter les essais.
 *
 * <p>L'adresse recherchee n'est <strong>pas</strong> conservee : seule la date et le
 * partenaire qui a cherche le sont. On compte des tentatives, on ne garde pas un
 * carnet d'adresses.</p>
 */
@Entity
@Table(name = "staff_lookup_attempts")
public class StaffLookupAttempt {
    @Id private UUID id;
    @Column(name = "partner_id", nullable = false, length = 60) private String partnerId;
    @Column(name = "attempted_at", nullable = false) private Instant attemptedAt;

    protected StaffLookupAttempt() {}

    public StaffLookupAttempt(String partnerId) {
        this.id = UUID.randomUUID();
        this.partnerId = partnerId;
        this.attemptedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getPartnerId() { return partnerId; }
    public Instant getAttemptedAt() { return attemptedAt; }
}
