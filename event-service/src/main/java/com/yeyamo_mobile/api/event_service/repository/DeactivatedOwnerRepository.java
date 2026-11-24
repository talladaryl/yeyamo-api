package com.yeyamo_mobile.api.event_service.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.yeyamo_mobile.api.event_service.models.DeactivatedOwner;

public interface DeactivatedOwnerRepository extends JpaRepository<DeactivatedOwner, String> {
}
