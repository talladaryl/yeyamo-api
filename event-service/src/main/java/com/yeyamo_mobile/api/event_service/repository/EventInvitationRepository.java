package com.yeyamo_mobile.api.event_service.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.yeyamo_mobile.api.event_service.models.EventInvitation;

public interface EventInvitationRepository extends JpaRepository<EventInvitation, UUID> {
    boolean existsByEventIdAndUserId(UUID eventId, String userId);
    Optional<EventInvitation> findByEventIdAndUserId(UUID eventId, String userId);
    List<EventInvitation> findByEventIdOrderByCreatedAtAsc(UUID eventId);

    /**
     * Les invitations qui touchent cette personne, dans les deux sens.
     *
     * <p>Celles qu'elle a recues et celles qu'elle a envoyees : les deux
     * portent son identifiant, et aucune ne doit survivre a l'effacement.</p>
     */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(
            "delete from EventInvitation i where i.userId = :userId or i.invitedBy = :userId")
    int deleteByUserIdOrInvitedBy(@org.springframework.data.repository.query.Param("userId") String userId);
}
