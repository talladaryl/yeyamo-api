package com.yeyamo_mobile.api.booking_service.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Une entree enregistree : qui a scanne, combien de personnes, quand (F3.2).
 *
 * <p><strong>Pourquoi un journal et pas seulement un compteur.</strong> Le
 * compteur dit COMBIEN sont entres ; il ne dit pas qui les a fait entrer ni
 * quand. Sur un differend -- « on m'a compte trois personnes alors que nous
 * etions deux » --, c'est cette table qui tranche, et elle seule.</p>
 *
 * <p><strong>L'idempotence face au double scan.</strong> La cle de tentative,
 * fournie par l'ecran de l'equipe, est unique par reservation
 * ({@code uk_booking_check_in_idempotency}). Rejouer la meme validation -- un
 * double appui, une reprise reseau -- ne compte donc pas deux fois : la seconde
 * ecriture est refusee par la base, et le service rend le meme resultat.</p>
 *
 * <p>Aucune donnee personnelle du client n'y figure : {@code scanned_by} est le
 * compte de l'equipe, pas celui de la personne entree.</p>
 */
@Entity
@Table(name = "booking_check_ins")
public class BookingCheckInEntity {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false)
    private BookingEntity booking;

    @Column(nullable = false)
    private int people;

    @Column(name = "scanned_by", nullable = false, length = 120)
    private String scannedBy;

    @Column(name = "idempotency_key", nullable = false, length = 160)
    private String idempotencyKey;

    @Column(name = "scanned_at", nullable = false)
    private Instant scannedAt;

    protected BookingCheckInEntity() {
    }

    public BookingCheckInEntity(BookingEntity booking, int people, String scannedBy, String idempotencyKey) {
        this.id = UUID.randomUUID();
        this.booking = booking;
        this.people = people;
        this.scannedBy = scannedBy;
        this.idempotencyKey = idempotencyKey;
        this.scannedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public int getPeople() {
        return people;
    }

    public String getScannedBy() {
        return scannedBy;
    }

    public Instant getScannedAt() {
        return scannedAt;
    }
}
