package com.yeyamo_mobile.api.event_service.event;

import org.springframework.data.jpa.repository.JpaRepository;

public interface EventPublicationBackfillRepository extends JpaRepository<EventPublicationBackfillEntity, String> {
}
