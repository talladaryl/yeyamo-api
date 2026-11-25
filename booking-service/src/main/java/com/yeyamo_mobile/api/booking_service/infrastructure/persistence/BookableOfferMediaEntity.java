package com.yeyamo_mobile.api.booking_service.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/**
 * Une image de la galerie d'une offre, à sa position.
 *
 * <p>La position 0 est la couverture. La clé primaire est
 * {@code (offer_id, position)} : deux images ne peuvent pas occuper la même place, et
 * l'ordre est une donnée, pas une convention de lecture.</p>
 */
@Entity
@Table(name = "bookable_offer_media")
@IdClass(BookableOfferMediaEntity.Key.class)
public class BookableOfferMediaEntity {

    @Id
    @Column(name = "offer_id", nullable = false)
    private UUID offerId;

    @Id
    @Column(nullable = false)
    private int position;

    @Column(name = "media_id", nullable = false)
    private UUID mediaId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected BookableOfferMediaEntity() {}

    public BookableOfferMediaEntity(UUID offerId, UUID mediaId, int position) {
        this.offerId = offerId;
        this.mediaId = mediaId;
        this.position = position;
        this.createdAt = Instant.now();
    }

    public UUID getOfferId() { return offerId; }
    public UUID getMediaId() { return mediaId; }
    public int getPosition() { return position; }
    public Instant getCreatedAt() { return createdAt; }

    /** Clé composite, requise par JPA pour une table sans identifiant propre. */
    public static class Key implements java.io.Serializable {
        private UUID offerId;
        private int position;

        public Key() {}

        public Key(UUID offerId, int position) {
            this.offerId = offerId;
            this.position = position;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Key key)) return false;
            return position == key.position && java.util.Objects.equals(offerId, key.offerId);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(offerId, position);
        }
    }
}
