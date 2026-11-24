package com.yeyamo_mobile.api.gamification_service.infrastructure.persistence;import java.util.*;import org.springframework.data.jpa.repository.JpaRepository;public interface BadgeRepository extends JpaRepository<BadgeEntity,UUID>{boolean existsByUserIdAndBadgeCode(String user,String code);List<BadgeEntity>findByUserIdOrderByEarnedAtDesc(String user);
 /** Les badges de cette personne. */
 @org.springframework.data.jpa.repository.Modifying
 @org.springframework.data.jpa.repository.Query("delete from BadgeEntity e where e.userId = :userId")
 int deleteByUserId(@org.springframework.data.repository.query.Param("userId")String userId);
}
