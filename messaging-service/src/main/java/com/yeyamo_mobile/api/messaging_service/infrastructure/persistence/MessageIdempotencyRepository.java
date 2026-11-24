package com.yeyamo_mobile.api.messaging_service.infrastructure.persistence;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MessageIdempotencyRepository extends JpaRepository<MessageIdempotencyEntity, MessageIdempotencyId> {
    Optional<MessageIdempotencyEntity> findBySenderIdAndClientMessageId(String senderId, String clientMessageId);

    /** Les cles d'idempotence de cette personne, supprimees a l'effacement. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from MessageIdempotencyEntity e where e.senderId = :senderId")
    int deleteBySenderId(@org.springframework.data.repository.query.Param("senderId") String senderId);
}
