package com.yeyamo_mobile.api.booking_service.infrastructure.persistence;import java.time.Instant;import java.util.*;import org.springframework.data.jpa.repository.*;import org.springframework.data.repository.query.Param;import jakarta.persistence.LockModeType;
public interface BookingRepository extends JpaRepository<BookingEntity,UUID>,JpaSpecificationExecutor<BookingEntity>{@Override @EntityGraph(attributePaths="slot")org.springframework.data.domain.Page<BookingEntity>findAll(org.springframework.data.jpa.domain.Specification<BookingEntity>spec,org.springframework.data.domain.Pageable pageable);@EntityGraph(attributePaths="slot")org.springframework.data.domain.Page<BookingEntity>findByUserIdOrderByCreatedAtDesc(String user,org.springframework.data.domain.Pageable pageable);
    /**
     * « Mes reservations », LES PROCHAINES D'ABORD (F3.1).
     *
     * <p><strong>Ce qui n'allait pas.</strong> La liste etait triee par date de
     * CREATION decroissante : une reservation enregistree hier pour dans six mois
     * passait devant celle de demain matin. F3.1 demande l'ordre utile -- ce qui
     * vient, puis ce qui est passe.</p>
     *
     * <p><strong>Les trois cles de tri.</strong> La premiere separe le futur du
     * passe. La deuxieme ordonne le FUTUR du plus proche au plus lointain ; elle vaut
     * null pour le passe, et PostgreSQL place les nulls en dernier en ordre
     * croissant, donc elle ne departage que le futur. La troisieme ordonne le PASSE
     * du plus recent au plus ancien, et elle est sans effet sur le futur, que la
     * deuxieme a deja departage.</p>
     *
     * <p>L'ancienne methode reste : elle n'avait qu'un appelant, mais la retirer
     * elargirait ce lot sans raison.</p>
     */
    @EntityGraph(attributePaths="slot")
    @Query("""
            select b from BookingEntity b
            where b.userId = :user
            order by case when b.slot.startsAt >= :now then 0 else 1 end,
                     case when b.slot.startsAt >= :now then b.slot.startsAt end asc,
                     b.slot.startsAt desc
            """)
    org.springframework.data.domain.Page<BookingEntity> findMineUpcomingFirst(
            @Param("user") String user,
            @Param("now") java.time.Instant now,
            org.springframework.data.domain.Pageable pageable);
@EntityGraph(attributePaths="slot")org.springframework.data.domain.Page<BookingEntity>findBySlotOwnerUserIdOrderByCreatedAtDesc(String owner,org.springframework.data.domain.Pageable pageable);@EntityGraph(attributePaths="slot")@Query("select b from BookingEntity b where b.id=:id")Optional<BookingEntity>findDetailedById(@Param("id")UUID id);Optional<BookingEntity>findByReference(String reference);@Lock(LockModeType.PESSIMISTIC_WRITE)@Query("select b from BookingEntity b where b.id=:id")Optional<BookingEntity>findLocked(@Param("id")UUID id);
 @Query(value="SELECT COUNT(*),COUNT(*) FILTER (WHERE status='PENDING'),COUNT(*) FILTER (WHERE status='CONFIRMED'),COUNT(*) FILTER (WHERE status='CANCELLED'),COUNT(*) FILTER (WHERE status='COMPLETED'),COALESCE(SUM(total_amount),0) FROM bookings WHERE (:fromAt IS NULL OR created_at>=:fromAt) AND (:toAt IS NULL OR created_at<=:toAt)",nativeQuery=true)Object[] adminStats(@Param("fromAt")Instant fromAt,@Param("toAt")Instant toAt);
 Optional<BookingEntity> findFirstByUserIdAndActivityIdAndActivityTypeAndStatusOrderByCompletedAtDesc(String userId,String activityId,com.yeyamo_mobile.api.booking_service.domain.ActivityType activityType,com.yeyamo_mobile.api.booking_service.domain.BookingStatus status);

 /**
  * Les reservations qui attendent un paiement depuis trop longtemps (X7 §3.9).
  *
  * <p>Elles tiennent de la capacite de creneau ({@code activity_slots.reserved_count})
  * et rien ne la rendait : booking-service n'avait <strong>aucun</strong>
  * ordonnanceur d'expiration. Un paiement abandonne immobilisait donc la place
  * jusqu'a la date de l'activite.</p>
  *
  * <p>Seules {@code PENDING} avec un paiement {@code AUTHORIZATION_PENDING} :
  * une reservation confirmee a ete payee, une annulee a deja rendu sa place.</p>
  */
 @Query("select b.id from BookingEntity b where b.status = com.yeyamo_mobile.api.booking_service.domain.BookingStatus.PENDING "
         + "and b.paymentStatus = com.yeyamo_mobile.api.booking_service.domain.PaymentStatus.AUTHORIZATION_PENDING "
         + "and b.createdAt <= :threshold order by b.createdAt asc")
 List<UUID> findStalePendingPaymentIds(@Param("threshold")Instant threshold,org.springframework.data.domain.Limit limit);

 // ------------------------------------------------------------- P5 : les offres

 /**
  * Combien de reservations actives porte une offre.
  *
  * <p>Ce compte decide des verrous : des la premiere reservation confirmee, le type,
  * le tarif, les regles et le lieu de l'offre ne changent plus. {@code PENDING} compte
  * aussi, parce qu'une reservation en attente de paiement tient une place et a deja vu
  * les conditions annoncees.</p>
  */
 @Query("select count(b) from BookingEntity b where b.slot.offerId = :offerId "
         + "and b.status in (com.yeyamo_mobile.api.booking_service.domain.BookingStatus.PENDING, "
         + "com.yeyamo_mobile.api.booking_service.domain.BookingStatus.CONFIRMED)")
 long countActiveByOffer(@Param("offerId") UUID offerId);

 /** Les reservations actives d'une offre sur ses creneaux a venir. */
 @Query("select count(b) from BookingEntity b where b.slot.offerId = :offerId "
         + "and b.slot.startsAt > :after "
         + "and b.status in (com.yeyamo_mobile.api.booking_service.domain.BookingStatus.PENDING, "
         + "com.yeyamo_mobile.api.booking_service.domain.BookingStatus.CONFIRMED)")
 long countUpcomingByOffer(@Param("offerId") UUID offerId, @Param("after") Instant after);

 /** Les reservations actives d'un creneau : un creneau qui en a ne se supprime pas. */
 @Query("select count(b) from BookingEntity b where b.slot.id = :slotId "
         + "and b.status in (com.yeyamo_mobile.api.booking_service.domain.BookingStatus.PENDING, "
         + "com.yeyamo_mobile.api.booking_service.domain.BookingStatus.CONFIRMED)")
 long countActiveBySlot(@Param("slotId") UUID slotId);

 /** Les reservations d'un creneau, pour la liste des participants. */
 @EntityGraph(attributePaths="slot")
 @Query("select b from BookingEntity b where b.slot.id = :slotId order by b.createdAt asc")
 List<BookingEntity> findBySlot(@Param("slotId") UUID slotId);
}
