package com.yeyamo_mobile.api.discovery_service.infrastructure.backfill;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DiscoveryBackfillRepository extends JpaRepository<DiscoveryBackfillEntity, String> {
}
