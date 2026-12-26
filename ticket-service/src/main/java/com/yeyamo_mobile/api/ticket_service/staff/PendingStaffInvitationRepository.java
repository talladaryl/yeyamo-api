package com.yeyamo_mobile.api.ticket_service.staff;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PendingStaffInvitationRepository extends JpaRepository<PendingStaffInvitation, UUID> {

    Optional<PendingStaffInvitation> findByEventIdAndEmailHash(String eventId, String emailHash);

    /**
     * Toutes les invitations en attente pour cette empreinte, tous evenements
     * confondus : a la creation d'un compte, on ne connait que l'adresse.
     */
    List<PendingStaffInvitation> findByEmailHashAndStatus(String emailHash, PendingStaffInvitation.Status status);
}
