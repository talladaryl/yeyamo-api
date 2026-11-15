package com.yeyamo_mobile.api.event_service.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;

import com.yeyamo_mobile.api.event_service.enums.RegistrationStatus;
import com.yeyamo_mobile.api.event_service.models.EventRegistration;

public interface EventRegistrationRepository extends JpaRepository<EventRegistration, UUID> {

    Optional<EventRegistration> findByEventIdAndUserId(UUID eventId, String userId);

    boolean existsByEventIdAndUserIdAndStatus(UUID eventId, String userId, RegistrationStatus status);

    List<EventRegistration> findByUserIdAndStatusOrderByRegisteredAtDesc(
            String userId, RegistrationStatus status, Pageable pageable);

    List<EventRegistration> findByEventIdAndStatusOrderByRegisteredAtAsc(
            UUID eventId, RegistrationStatus status, Pageable pageable);

    @Query("select r.userId from EventRegistration r where r.event.id = :eventId and r.status = :status")
    List<String> findUserIdsByEventIdAndStatus(UUID eventId, RegistrationStatus status);

    /**
     * Everyone still registered for an event, oldest registration first.
     *
     * <p>"Still registered" is {@code status <> CANCELLED} rather than
     * {@code = CONFIRMED}: a PENDING registration is a live one, and the
     * outing group is built from the people who are coming, not only from the
     * ones whose payment or approval already went through.</p>
     */
    @Query("select r.userId from EventRegistration r where r.event.id = :eventId and r.status <> :excludedStatus order by r.registeredAt asc")
    List<String> findActiveUserIdsByEventId(UUID eventId, RegistrationStatus excludedStatus);
}
