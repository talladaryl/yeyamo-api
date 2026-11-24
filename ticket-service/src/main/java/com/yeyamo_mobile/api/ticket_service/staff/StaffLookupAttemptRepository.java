package com.yeyamo_mobile.api.ticket_service.staff;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StaffLookupAttemptRepository extends JpaRepository<StaffLookupAttempt, UUID> {

    @Query("SELECT count(a) FROM StaffLookupAttempt a WHERE a.partnerId = :partnerId AND a.attemptedAt > :since")
    long countSince(@Param("partnerId") String partnerId, @Param("since") Instant since);
}
