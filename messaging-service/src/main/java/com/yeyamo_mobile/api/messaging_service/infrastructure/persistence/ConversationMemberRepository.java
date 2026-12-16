package com.yeyamo_mobile.api.messaging_service.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.data.domain.*;
import com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.InboxConversationRow;
import com.yeyamo_mobile.api.messaging_service.domain.MemberStatus;

@Repository
public interface ConversationMemberRepository extends JpaRepository<ConversationMemberEntity, ConversationMemberId> {
    /**
     * L'exclusion des membres dont le compte est masque.
     *
     * <p>Fragment partage par la liste des membres et les deux comptages, pour
     * qu'ils ne puissent pas diverger : {@code memberCount} doit toujours
     * correspondre a ce que la liste montre.</p>
     */
    String MASKED_MEMBER = "and not exists ("
            + "select 1 from DeactivatedAuthorEntity d where d.authorId = m.userId and d.masked = true)";

    /** Les membres d'une conversation, sans ceux dont le compte est masque. */
    @Query("select m from ConversationMemberEntity m where m.conversationId = :conversationId "
            + MASKED_MEMBER)
    List<ConversationMemberEntity> findByConversationId(@Param("conversationId") UUID conversationId);

    /** Les conversations de cette personne, quel que soit l'etat de son compte. */
    List<ConversationMemberEntity> findByUserId(String userId);

    /**
     * Retire cette personne de toutes ses conversations.
     *
     * <p>Les lignes sont supprimees et non passees a REMOVED : c'est le lien
     * entre la personne et la conversation qui doit disparaitre. Le
     * {@code memberCount} est calcule a la demande, il suit donc tout seul.</p>
     */
    @Modifying
    @Query("delete from ConversationMemberEntity m where m.userId = :userId")
    int deleteByUserId(@Param("userId") String userId);
    Optional<ConversationMemberEntity> findByConversationIdAndUserId(UUID conversationId, String userId);
    List<ConversationMemberEntity> findByUserIdAndStatus(String userId, MemberStatus status);
    List<ConversationMemberEntity> findByConversationIdIn(List<UUID> conversationIds);
    /** Counted in the database, not from a list that a caller may have filtered or paged. */
    @Query("select count(m) from ConversationMemberEntity m where m.conversationId = :conversationId "
            + "and m.status = :status " + MASKED_MEMBER)
    long countByConversationIdAndStatus(@Param("conversationId") UUID conversationId,
            @Param("status") MemberStatus status);
    @Query("SELECT m.conversationId, COUNT(m) FROM ConversationMemberEntity m "
            + "WHERE m.conversationId IN :ids AND m.status = :status " + MASKED_MEMBER
            + " GROUP BY m.conversationId")
    List<Object[]> countActiveByConversationIds(@Param("ids") List<UUID> ids, @Param("status") MemberStatus status);

    /**
     * Les conversations de la boite de reception.
     *
     * <p>C6 0.1. Une conversation « supprimee pour soi » est exclue tant qu'aucun
     * message posterieur au repere n'est arrive : c'est ce fragment, et lui seul,
     * qui la fait revenir -- sans toucher a la conversation ni aux autres
     * membres.</p>
     */
    String NOT_CLEARED = "and (m.clearedAt is null or (c.lastMessageAt is not null and c.lastMessageAt > m.clearedAt)) ";

    @Query("SELECT new com.yeyamo_mobile.api.messaging_service.application.MessagingDtos$InboxConversationRow(c.id, c.type, c.title, m.role, c.updatedAt, c.lastMessagePreview, c.lastMessageAt) " +
           "FROM ConversationMemberEntity m, ConversationEntity c " +
           "WHERE m.conversationId = c.id AND m.userId = :userId AND m.status = :status " + NOT_CLEARED +
           "ORDER BY c.updatedAt DESC")
    List<InboxConversationRow> findUserConversationSummaries(@Param("userId") String userId, @Param("status") MemberStatus status);
    @Query(value="SELECT new com.yeyamo_mobile.api.messaging_service.application.MessagingDtos$InboxConversationRow(c.id, c.type, c.title, m.role, c.updatedAt, c.lastMessagePreview, c.lastMessageAt) FROM ConversationMemberEntity m, ConversationEntity c WHERE m.conversationId = c.id AND m.userId = :userId AND m.status = :status " + NOT_CLEARED + "ORDER BY c.updatedAt DESC",countQuery="SELECT count(m) FROM ConversationMemberEntity m, ConversationEntity c WHERE m.conversationId = c.id AND m.userId = :userId AND m.status = :status " + NOT_CLEARED)
    Page<InboxConversationRow> findUserConversationSummaries(@Param("userId") String userId,@Param("status") MemberStatus status,Pageable pageable);
}
