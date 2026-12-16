package com.yeyamo_mobile.api.messaging_service.infrastructure.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.yeyamo_mobile.api.messaging_service.domain.MemberStatus;

@Repository
public interface MessageRepository extends JpaRepository<MessageEntity, UUID> {

    /**
     * L'exclusion des expediteurs dont le compte est masque.
     *
     * <p>Fragment partage par les trois lectures, pour qu'elles ne puissent pas
     * diverger : la liste, la pagination et le compte des non-lus doivent
     * cacher exactement les memes messages.</p>
     */
    String MASKED_SENDER = "and not exists ("
            + "select 1 from DeactivatedAuthorEntity d where d.authorId = m.senderId and d.masked = true)";

    /** Les conversations ou cette personne a envoye au moins un message. */
    @Query("select distinct m.conversationId from MessageEntity m where m.senderId = :senderId")
    List<UUID> findConversationIdsOf(@Param("senderId") String senderId);
    /**
     * Les messages d'une conversation, sans ceux d'un compte masque.
     *
     * <p>Le NOT EXISTS porte sur l'<strong>expediteur</strong> et non sur le
     * message : un message envoye apres la desactivation, par un jeton encore
     * valide, disparait lui aussi.</p>
     */
    @Query("select m from MessageEntity m where m.conversationId = :conversationId "
            + MASKED_SENDER + " order by m.sentAt desc, m.id desc")
    Slice<MessageEntity> findByConversationIdOrderBySentAtDescIdDesc(
            @Param("conversationId") UUID conversationId, Pageable pageable);
    @Query("select m from MessageEntity m where m.conversationId = :conversationId "
            + "and (m.sentAt < :before or (:beforeId is not null and m.sentAt = :before and m.id < :beforeId)) "
            + MASKED_SENDER + " order by m.sentAt desc, m.id desc")
    Slice<MessageEntity> findByConversationIdBeforeCursor(@Param("conversationId") UUID conversationId, @Param("before") Instant before, @Param("beforeId") UUID beforeId, Pageable pageable);
    /** Les messages epingles d'une conversation, du plus recemment epingle au plus ancien (C6c G4). */
    @Query("select m from MessageEntity m where m.conversationId = :conversationId and m.pinnedAt is not null "
            + MASKED_SENDER + " order by m.pinnedAt desc")
    List<MessageEntity> findPinned(@Param("conversationId") UUID conversationId);

    /** Un message cache ne doit pas compter comme non lu. */
    @Query("select m.conversationId, count(m) from MessageEntity m, ConversationMemberEntity member "
            + "where member.conversationId = m.conversationId and member.userId = :viewerId "
            + "and member.status = :status and m.conversationId in :conversationIds "
            + "and m.senderId <> :viewerId and (member.lastReadAt is null or m.sentAt > member.lastReadAt) "
            + "and m.deletedAt is null " + MASKED_SENDER + " group by m.conversationId")
    List<Object[]> countUnreadForViewer(@Param("viewerId") String viewerId, @Param("status") MemberStatus status, @Param("conversationIds") List<UUID> conversationIds);
}
