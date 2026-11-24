package com.yeyamo_mobile.api.commerce_service.partner;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PartnerStatusProjectionRepository extends JpaRepository<PartnerStatusProjection, String> {
    Optional<PartnerStatusProjection> findByOwnerUserId(String ownerUserId);
}
