package com.yeyamo_mobile.api.place_service.proposal;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Le lien entre une proposition de lieu et l'evenement qui l'a faite.
 *
 * <p>La cle primaire est l'identifiant de l'evenement : un evenement rejoue ne cree
 * donc rien de plus, sans qu'il faille une table de recus separee.</p>
 */
@Entity
@Table(name = "place_event_proposals")
public class PlaceEventProposal {
    @Id
    @Column(name = "event_id", length = 80) private String eventId;
    @Column(name = "place_id", nullable = false) private UUID placeId;
    @Column(name = "partner_id") private UUID partnerId;
    /** Vrai quand l'evenement a ete rattache a un lieu deja publie, sans rien creer. */
    @Column(nullable = false) private boolean matched;
    @Column(name = "received_at", nullable = false) private Instant receivedAt;

    protected PlaceEventProposal() {}

    public PlaceEventProposal(String eventId, UUID placeId, UUID partnerId, boolean matched) {
        this.eventId = eventId;
        this.placeId = placeId;
        this.partnerId = partnerId;
        this.matched = matched;
        this.receivedAt = Instant.now();
    }

    public String getEventId() { return eventId; }
    public UUID getPlaceId() { return placeId; }
    public UUID getPartnerId() { return partnerId; }
    public boolean isMatched() { return matched; }
    public Instant getReceivedAt() { return receivedAt; }
}
