package com.yeyamo_mobile.api.interaction_service.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDeactivatedAuthorRepository extends JpaRepository<DeactivatedAuthorEntity, String> {
}
