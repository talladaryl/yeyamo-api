package com.yeyamo_mobile.api.event_service.repository;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import com.yeyamo_mobile.api.event_service.models.EventCreateIdempotency;

public interface EventCreateIdempotencyRepository extends JpaRepository<EventCreateIdempotency, UUID> {
    Optional<EventCreateIdempotency> findByOwnerUserIdAndIdempotencyKey(String ownerUserId, String idempotencyKey);

    /** Les cles de creation de cette personne, supprimees a l'effacement. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(
            "delete from EventCreateIdempotency e where e.ownerUserId = :ownerUserId")
    int deleteByOwnerUserId(@org.springframework.data.repository.query.Param("ownerUserId") String ownerUserId);
}
