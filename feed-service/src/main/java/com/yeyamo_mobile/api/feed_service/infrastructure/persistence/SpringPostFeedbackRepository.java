package com.yeyamo_mobile.api.feed_service.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SpringPostFeedbackRepository extends JpaRepository<PostFeedbackEntity, UUID> {
    Optional<PostFeedbackEntity> findByViewerIdAndPostId(String viewerId, UUID postId);

    /** Les avis de ce spectateur, supprimes a l'effacement de son compte. */
    @Modifying
    @Query("delete from PostFeedbackEntity f where f.viewerId = :viewerId")
    int deleteByViewerId(@Param("viewerId") String viewerId);
}
