package com.yeyamo_mobile.api.feed_service.infrastructure.backfill;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FeedProjectionBackfillRepository extends JpaRepository<FeedProjectionBackfillEntity, String> {
}
