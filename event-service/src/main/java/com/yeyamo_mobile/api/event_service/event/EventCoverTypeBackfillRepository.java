package com.yeyamo_mobile.api.event_service.event;

import org.springframework.data.jpa.repository.JpaRepository;

/** Le depot de la trace du rattrapage des types de couverture (F2.2). */
public interface EventCoverTypeBackfillRepository extends JpaRepository<EventCoverTypeBackfillEntity, String> {
}
