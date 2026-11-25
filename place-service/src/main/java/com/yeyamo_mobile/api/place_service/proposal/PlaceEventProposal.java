package com.yeyamo_mobile.api.place_service.proposal;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/**
 * Le lien entre une proposition de lieu et le sujet qui l'a faite.
 *
 * <p>Un sujet est un <strong>événement</strong> ou une <strong>offre réservable</strong>
 * ({@code EVENT} ou {@code OFFER}). La clé primaire est le couple
 * {@code (subject_type, subject_id)} : un sujet rejoué ne crée donc rien de plus, sans
 * qu'il faille une table de reçus séparée, et un événement et une offre ne peuvent pas
 * se confondre même en portant le même identifiant.</p>
 *
 * <p>Avant P5, la clé était le seul {@code event_id} : les lignes existantes sont donc
 * des événements, et la migration leur pose {@code subject_type = 'EVENT'}.</p>
 */
@Entity
@Table(name = "place_event_proposals")
@IdClass(PlaceEventProposal.Key.class)
public class PlaceEventProposal {

    public static final String EVENT = "EVENT";
    public static final String OFFER = "OFFER";

    @Id
    @Column(name = "subject_type", length = 10) private String subjectType;
    @Id
    @Column(name = "subject_id", length = 80) private String subjectId;
    @Column(name = "place_id", nullable = false) private UUID placeId;
    @Column(name = "partner_id") private UUID partnerId;
    /** Vrai quand le sujet a ete rattache a un lieu deja publie, sans rien creer. */
    @Column(nullable = false) private boolean matched;
    @Column(name = "received_at", nullable = false) private Instant receivedAt;

    protected PlaceEventProposal() {}

    public PlaceEventProposal(String subjectType, String subjectId, UUID placeId, UUID partnerId, boolean matched) {
        this.subjectType = subjectType == null ? EVENT : subjectType;
        this.subjectId = subjectId;
        this.placeId = placeId;
        this.partnerId = partnerId;
        this.matched = matched;
        this.receivedAt = Instant.now();
    }

    /** Un événement, forme historique conservée pour les appelants existants. */
    public static PlaceEventProposal forEvent(String eventId, UUID placeId, UUID partnerId, boolean matched) {
        return new PlaceEventProposal(EVENT, eventId, placeId, partnerId, matched);
    }

    public static PlaceEventProposal forOffer(String offerId, UUID placeId, UUID partnerId, boolean matched) {
        return new PlaceEventProposal(OFFER, offerId, placeId, partnerId, matched);
    }

    public String getSubjectType() { return subjectType; }
    public String getSubjectId() { return subjectId; }
    public UUID getPlaceId() { return placeId; }
    public UUID getPartnerId() { return partnerId; }
    public boolean isMatched() { return matched; }
    public Instant getReceivedAt() { return receivedAt; }

    /** Vrai pour un événement : le cas d'origine, et le seul avant P5. */
    public boolean isEvent() {
        return EVENT.equals(subjectType);
    }

    public Key key() {
        return new Key(subjectType, subjectId);
    }

    /** Clé composite du sujet. */
    public static class Key implements Serializable {
        private String subjectType;
        private String subjectId;

        public Key() {}

        public Key(String subjectType, String subjectId) {
            this.subjectType = subjectType;
            this.subjectId = subjectId;
        }

        public String getSubjectType() { return subjectType; }
        public String getSubjectId() { return subjectId; }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Key key)) return false;
            return Objects.equals(subjectType, key.subjectType) && Objects.equals(subjectId, key.subjectId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(subjectType, subjectId);
        }
    }
}
