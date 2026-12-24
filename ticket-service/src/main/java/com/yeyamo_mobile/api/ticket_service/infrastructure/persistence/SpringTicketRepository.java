package com.yeyamo_mobile.api.ticket_service.infrastructure.persistence;

import com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SpringTicketRepository extends JpaRepository<TicketEntity, UUID> {
    
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM TicketEntity t WHERE t.id = :id")
    Optional<TicketEntity> findByIdForUpdate(@Param("id") UUID id);
    
    Optional<TicketEntity> findBySerialNumber(String serialNumber);
    
    List<TicketEntity> findByOrderIdOrderByCreatedAtAsc(UUID orderId);

    /**
     * Les billets gratuits que ce compte detient deja pour cet evenement.
     *
     * <p>Un billet est gratuit quand la commande dont il vient a un total nul. Les
     * billets annules ne comptent pas : ils ne sont plus detenus.</p>
     */
    @Query("SELECT count(t) FROM TicketEntity t, TicketOrderEntity o "
            + "WHERE t.orderId = o.id AND t.ownerUserId = :userId AND t.eventId = :eventId "
            + "AND o.totalAmount = 0 AND t.status <> com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus.CANCELLED")
    long countFreeTicketsHeld(@Param("userId") String userId, @Param("eventId") String eventId);
    
    List<TicketEntity> findByOwnerUserIdOrderByCreatedAtDesc(String ownerUserId);

    /**
     * Les billets valides qui n'ont pas encore recu leur rappel (T2-C 8.1).
     *
     * <p>Seul {@code VALID} est retenu : un billet annule, rembourse, revoque,
     * expire ou deja utilise n'a plus de rappel a recevoir. C'est aussi ce qui
     * garantit qu'une annulation entre l'obtention et J-2 eteint le rappel sans
     * aucun traitement particulier.</p>
     */
    @Query("select t from TicketEntity t where t.status = :status and t.reminderSentAt is null")
    List<TicketEntity> findPendingReminders(@Param("status")
            com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus status);

    /**
     * Pose le marquage, et dit si c'est cette instance qui l'a pose (T2-C 8.2).
     *
     * <p>Rend {@code 1} pour la premiere instance, {@code 0} pour toutes les
     * suivantes : c'est le verrou, sans table de verrous ni coordination externe.
     * L'envoi n'a lieu que si cette methode rend {@code 1}.</p>
     */
    @org.springframework.data.jpa.repository.Modifying
    @Query("update TicketEntity t set t.reminderSentAt = :sentAt where t.id = :id and t.reminderSentAt is null")
    int markReminderSent(@Param("id") UUID id, @Param("sentAt") java.time.Instant sentAt);
    /**
     * Les billets emis et non annules d'un evenement, payants ou gratuits.
     *
     * <p>Une reservation de place en cours ne compte pas : elle ne produit aucun
     * billet. Un billet annule ou rembourse n'est plus detenu.</p>
     */
    @Query("SELECT count(t) FROM TicketEntity t WHERE t.eventId = :eventId "
            + "AND t.status NOT IN (com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus.CANCELLED, "
            + "com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus.REFUNDED)")
    long countIssuedForEvent(@Param("eventId") String eventId);

    /** Les billets emis et non annules d'un type donne. */
    @Query("SELECT count(t) FROM TicketEntity t WHERE t.ticketTypeId = :typeId "
            + "AND t.status NOT IN (com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus.CANCELLED, "
            + "com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus.REFUNDED)")
    long countIssuedForType(@Param("typeId") UUID typeId);

    
    @Query("SELECT t FROM TicketEntity t WHERE t.ownerUserId = :userId AND t.status = :status ORDER BY t.createdAt DESC")
    List<TicketEntity> findByOwnerUserIdAndStatus(@Param("userId") String userId, @Param("status") TicketStatus status);
    
    @Query("SELECT t FROM TicketEntity t WHERE t.eventId = :eventId AND t.status = 'VALID' ORDER BY t.createdAt DESC")
    List<TicketEntity> findValidTicketsByEvent(@Param("eventId") String eventId);
    
    @Query("SELECT COUNT(t) FROM TicketEntity t WHERE t.eventId = :eventId AND t.status = 'USED'")
    long countUsedTicketsByEvent(@Param("eventId") String eventId);
    List<TicketEntity> findByEventIdOrderByCreatedAtDesc(String eventId);
    long countByEventIdAndStatus(String eventId,TicketStatus status);

    @Query("""
        SELECT COUNT(t) FROM TicketEntity t
        WHERE t.ownerUserId = :userId AND t.eventId = :eventId
          AND t.status NOT IN ('CANCELLED', 'REFUNDED', 'EXPIRED', 'REVOKED')
        """)
    long countOwnedTicketsForEvent(@Param("userId") String userId, @Param("eventId") String eventId);
}
