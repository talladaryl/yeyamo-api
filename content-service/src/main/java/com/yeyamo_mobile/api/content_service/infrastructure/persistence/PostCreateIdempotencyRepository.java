package com.yeyamo_mobile.api.content_service.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PostCreateIdempotencyRepository extends JpaRepository<PostCreateIdempotencyEntity, UUID> {
    Optional<PostCreateIdempotencyEntity> findByAuthorIdAndIdempotencyKey(String authorId, String idempotencyKey);
}
