package com.yeyamo_mobile.api.catalog_service.partner;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PartnerStatusProjectionRepository extends JpaRepository<PartnerStatusProjection, UUID> {
    Optional<PartnerStatusProjection> findByOwnerUserId(String ownerUserId);
}
