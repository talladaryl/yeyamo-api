package com.yeyamo_mobile.api.booking_service.infrastructure.persistence;import java.time.Instant;import java.util.*;import org.springframework.data.jpa.repository.*;import org.springframework.data.repository.query.Param;import jakarta.persistence.LockModeType;
public interface BookingRepository extends JpaRepository<BookingEntity,UUID>,JpaSpecificationExecutor<BookingEntity>{@Override @EntityGraph(attributePaths="slot")org.springframework.data.domain.Page<BookingEntity>findAll(org.springframework.data.jpa.domain.Specification<BookingEntity>spec,org.springframework.data.domain.Pageable pageable);@EntityGraph(attributePaths="slot")org.springframework.data.domain.Page<BookingEntity>findByUserIdOrderByCreatedAtDesc(String user,org.springframework.data.domain.Pageable pageable);@EntityGraph(attributePaths="slot")org.springframework.data.domain.Page<BookingEntity>findBySlotOwnerUserIdOrderByCreatedAtDesc(String owner,org.springframework.data.domain.Pageable pageable);@EntityGraph(attributePaths="slot")@Query("select b from BookingEntity b where b.id=:id")Optional<BookingEntity>findDetailedById(@Param("id")UUID id);Optional<BookingEntity>findByReference(String reference);@Lock(LockModeType.PESSIMISTIC_WRITE)@Query("select b from BookingEntity b where b.id=:id")Optional<BookingEntity>findLocked(@Param("id")UUID id);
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
}
