package com.yeyamo_mobile.api.booking_service.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Le journal des entrees d'une reservation (F3.2). */
public interface BookingCheckInRepository extends JpaRepository<BookingCheckInEntity, UUID> {

    /**
     * L'entree deja enregistree sous cette cle, s'il y en a une.
     *
     * <p>Lue AVANT d'ecrire : c'est elle qui rend un double scan idempotent, sans
     * attendre que la base refuse l'insertion. L'index unique reste la seconde
     * barriere, pour deux scans vraiment simultanes.</p>
     */
    @Query("select c from BookingCheckInEntity c where c.booking.id = :bookingId "
            + "and c.idempotencyKey = :key")
    Optional<BookingCheckInEntity> findByBookingAndKey(@Param("bookingId") UUID bookingId,
            @Param("key") String key);

    /** Le journal complet d'une reservation, du plus ancien au plus recent. */
    @Query("select c from BookingCheckInEntity c where c.booking.id = :bookingId order by c.scannedAt asc")
    List<BookingCheckInEntity> findByBooking(@Param("bookingId") UUID bookingId);
}
