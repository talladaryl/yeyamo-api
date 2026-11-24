package com.yeyamo_mobile.api.event_service.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.yeyamo_mobile.api.event_service.models.EventMedia;

public interface EventMediaRepository extends JpaRepository<EventMedia, UUID> {
    List<EventMedia> findByEventIdOrderByPositionAsc(UUID eventId);

    void deleteByEventId(UUID eventId);

    long countByEventId(UUID eventId);
}
