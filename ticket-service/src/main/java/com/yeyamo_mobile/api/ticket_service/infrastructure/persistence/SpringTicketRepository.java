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
