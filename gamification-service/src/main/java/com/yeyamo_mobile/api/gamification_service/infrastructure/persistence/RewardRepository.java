package com.yeyamo_mobile.api.gamification_service.infrastructure.persistence;import java.util.*;import org.springframework.data.jpa.repository.JpaRepository;public interface RewardRepository extends JpaRepository<RewardEntity,UUID>{boolean existsByUserIdAndRewardCodeAndSource(String user,String code,String source);List<RewardEntity>findByUserIdOrderByGrantedAtDesc(String user);
 /** Les recompenses de cette personne. */
 @org.springframework.data.jpa.repository.Modifying
 @org.springframework.data.jpa.repository.Query("delete from RewardEntity e where e.userId = :userId")
 int deleteByUserId(@org.springframework.data.repository.query.Param("userId")String userId);
}
