package com.yeyamo_mobile.api.place_service.event;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PlacePublicationBackfillRepository extends JpaRepository<PlacePublicationBackfillEntity, String> {
}
