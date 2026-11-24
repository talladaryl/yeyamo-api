package com.yeyamo_mobile.api.partner_service.infrastructure.messaging;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PartnerStatusBackfillRepository extends JpaRepository<PartnerStatusBackfillEntity, String> {
}
