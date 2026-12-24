package com.yeyamo_mobile.api.feed_service.infrastructure.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringBlockedAuthorRepository extends JpaRepository<BlockedAuthorEntity, UUID> {
    List<BlockedAuthorEntity> findByBlockerId(String blockerId);
    List<BlockedAuthorEntity> findByBlockedId(String blockedId);
    boolean existsByBlockerIdAndBlockedId(String blockerId, String blockedId);
    void deleteByBlockerIdAndBlockedId(String blockerId, String blockedId);
}
