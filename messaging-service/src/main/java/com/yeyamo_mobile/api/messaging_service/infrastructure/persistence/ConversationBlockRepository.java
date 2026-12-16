package com.yeyamo_mobile.api.messaging_service.infrastructure.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Les comptes bloques dans une conversation (C6c G2). */
@Repository
public interface ConversationBlockRepository extends JpaRepository<ConversationBlockEntity, ConversationMemberId> {

    List<ConversationBlockEntity> findByConversationId(UUID conversationId);

    boolean existsByConversationIdAndUserId(UUID conversationId, String userId);

    void deleteByConversationIdAndUserId(UUID conversationId, String userId);
}
