package com.yeyamo_mobile.api.messaging_service.infrastructure.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Les messages qu'une personne a supprimes pour elle seule (C6c G4). */
@Repository
public interface MessageHiddenForRepository extends JpaRepository<MessageHiddenForEntity, MessageHiddenForId> {

    boolean existsByMessageIdAndUserId(UUID messageId, String userId);

    /** Les messages caches a cette personne, parmi ceux qu'on s'apprete a servir. */
    @Query("select h.messageId from MessageHiddenForEntity h where h.userId = :userId and h.messageId in :messageIds")
    List<UUID> hiddenAmong(@Param("userId") String userId, @Param("messageIds") List<UUID> messageIds);
}
