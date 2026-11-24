package com.yeyamo_mobile.api.event_service.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.yeyamo_mobile.api.event_service.enums.RegistrationStatus;
import com.yeyamo_mobile.api.event_service.models.EventRegistration;

public interface EventRegistrationRepository extends JpaRepository<EventRegistration, UUID> {

    Optional<EventRegistration> findByEventIdAndUserId(UUID eventId, String userId);

    boolean existsByEventIdAndUserIdAndStatus(UUID eventId, String userId, RegistrationStatus status);

    List<EventRegistration> findByUserIdAndStatusOrderByRegisteredAtDesc(
            String userId, RegistrationStatus status, Pageable pageable);

    List<EventRegistration> findByEventIdAndStatusOrderByRegisteredAtAsc(
            UUID eventId, RegistrationStatus status, Pageable pageable);

    /**
     * Les participants d'une sortie, sans les comptes masques.
     *
     * <p>Le NOT EXISTS porte sur la <strong>personne</strong> et non sur
     * l'inscription : une inscription prise apres la desactivation, par un
     * jeton encore valide, disparait elle aussi.</p>
     */
    @Query("select r.userId from EventRegistration r where r.event.id = :eventId and r.status = :status "
            + "and not exists (select 1 from DeactivatedOwner d where d.userId = r.userId and d.masked = true)")
    List<String> findUserIdsByEventIdAndStatus(UUID eventId, RegistrationStatus status);

    /** Les inscriptions de cette personne a des sorties a venir. */
    @Query("select r from EventRegistration r where r.userId = :userId and r.status <> :excludedStatus "
            + "and r.event.startAt > :now")
    List<EventRegistration> findUpcomingOf(@Param("userId") String userId,
            @Param("excludedStatus") RegistrationStatus excludedStatus, @Param("now") java.time.Instant now);

    /** Toutes les inscriptions de cette personne, pour l'effacement. */
    List<EventRegistration> findByUserId(String userId);

    /**
     * Everyone still registered for an event, oldest registration first.
     *
     * <p>"Still registered" is {@code status <> CANCELLED} rather than
     * {@code = CONFIRMED}: a PENDING registration is a live one, and the
     * outing group is built from the people who are coming, not only from the
     * ones whose payment or approval already went through.</p>
     */
    @Query("select r.userId from EventRegistration r where r.event.id = :eventId and r.status <> :excludedStatus "
            + "and not exists (select 1 from DeactivatedOwner d where d.userId = r.userId and d.masked = true) "
            + "order by r.registeredAt asc")
    List<String> findActiveUserIdsByEventId(UUID eventId, RegistrationStatus excludedStatus);
}
