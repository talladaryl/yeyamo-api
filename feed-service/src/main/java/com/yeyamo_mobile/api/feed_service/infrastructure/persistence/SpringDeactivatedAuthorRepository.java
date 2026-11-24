package com.yeyamo_mobile.api.feed_service.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDeactivatedAuthorRepository extends JpaRepository<DeactivatedAuthorEntity, String> {
}
