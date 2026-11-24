package com.yeyamo_mobile.api.notification_service.infrastructure.persistence;
import java.time.Instant;import java.util.*;import org.springframework.data.domain.*;import org.springframework.data.jpa.repository.*;import org.springframework.data.repository.query.Param;
public interface SpringNotificationRepository extends JpaRepository<NotificationEntity,UUID>{boolean existsBySourceEventIdAndRecipientId(UUID eventId,String recipient);Page<NotificationEntity>findByRecipientIdOrderByCreatedAtDesc(String recipient,Pageable pageable);Page<NotificationEntity>findByRecipientIdAndReadAtIsNullOrderByCreatedAtDesc(String recipient,Pageable pageable);long countByRecipientIdAndReadAtIsNull(String recipient);@Query("select n.eventType,count(n) from NotificationEntity n where n.recipientId=:recipient and n.readAt is null and n.createdAt>:after and n.eventType<>'REENGAGEMENT_DIGEST' group by n.eventType")List<Object[]> countMeaningfulUnread(@Param("recipient")String recipient,@Param("after")Instant after);@Modifying@Query("update NotificationEntity n set n.readAt=:now where n.recipientId=:recipient and n.readAt is null")int markAllRead(@Param("recipient")String recipient,@Param("now")Instant now);
    /** Les notifications recues par cette personne. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from NotificationEntity n where n.recipientId = :recipientId")
    int deleteByRecipientId(@org.springframework.data.repository.query.Param("recipientId") String recipientId);
}
