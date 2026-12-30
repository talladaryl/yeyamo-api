package com.yeyamo_mobile.api.recommendation_service.infrastructure.backfill;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RecommendationBackfillRepository extends JpaRepository<RecommendationBackfillEntity, String> {
}
