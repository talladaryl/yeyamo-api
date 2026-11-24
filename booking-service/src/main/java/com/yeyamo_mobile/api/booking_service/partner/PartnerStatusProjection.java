package com.yeyamo_mobile.api.booking_service.partner;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Le statut d'un partenaire, tel que partner-service l'a publie. C'est la seule
 * barriere : le role {@code PARTNER} n'est jamais retire, donc il ne dit rien de ce
 * qu'un partenaire a le droit de faire.
 *
 * <p>{@code lastEventAt} est le curseur d'ordre : un evenement plus ancien que le
 * dernier applique pour ce partenaire est ignore, ce qui rend aussi un rejeu sans
 * effet.</p>
 */
@Entity
@Table(name = "partner_status_projection")
public class PartnerStatusProjection {
    public static final String APPROVED = "APPROVED";

    @Id
    @Column(name = "partner_id") private UUID partnerId;
    @Column(name = "owner_user_id", nullable = false, length = 120) private String ownerUserId;
    @Column(nullable = false, length = 40) private String status;
    @Column(name = "last_event_at", nullable = false) private Instant lastEventAt;

    protected PartnerStatusProjection() {}

    public PartnerStatusProjection(UUID partnerId, String ownerUserId, String status, Instant lastEventAt) {
        this.partnerId = partnerId;
        this.ownerUserId = ownerUserId;
        this.status = status;
        this.lastEventAt = lastEventAt;
    }

    /** Vrai si cet evenement est plus recent que le dernier applique. */
    public boolean accepts(Instant occurredAt) {
        return occurredAt != null && occurredAt.isAfter(lastEventAt);
    }

    public void apply(String ownerUserId, String status, Instant occurredAt) {
        this.ownerUserId = ownerUserId;
        this.status = status;
        this.lastEventAt = occurredAt;
    }

    public UUID getPartnerId() { return partnerId; }
    public String getOwnerUserId() { return ownerUserId; }
    public String getStatus() { return status; }
    public Instant getLastEventAt() { return lastEventAt; }
    public boolean isApproved() { return APPROVED.equals(status); }
}
