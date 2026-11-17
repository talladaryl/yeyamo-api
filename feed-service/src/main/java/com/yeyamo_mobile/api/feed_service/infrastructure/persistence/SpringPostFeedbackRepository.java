package com.yeyamo_mobile.api.feed_service.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringPostFeedbackRepository extends JpaRepository<PostFeedbackEntity, UUID> {
    Optional<PostFeedbackEntity> findByViewerIdAndPostId(String viewerId, UUID postId);
}
