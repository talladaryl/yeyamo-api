package com.yeyamo_mobile.api.gamification_service.infrastructure.persistence;import java.util.UUID;import org.springframework.data.domain.*;import org.springframework.data.jpa.repository.JpaRepository;public interface XpLedgerRepository extends JpaRepository<XpLedgerEntity,UUID>{boolean existsByEventId(UUID id);boolean existsByUserIdAndReasonAndSourceId(String user,String reason,String source);Page<XpLedgerEntity>findByUserId(String userId,Pageable pageable);
 /** Le journal d'experience de cette personne. */
 @org.springframework.data.jpa.repository.Modifying
 @org.springframework.data.jpa.repository.Query("delete from XpLedgerEntity e where e.userId = :userId")
 int deleteByUserId(@org.springframework.data.repository.query.Param("userId")String userId);
}
