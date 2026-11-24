package com.yeyamo_mobile.api.mission_reward_service.infrastructure.persistence;
import java.util.*;import org.springframework.data.jpa.repository.JpaRepository;
public interface RewardGrantRepository extends JpaRepository<RewardGrantEntity,UUID>{Optional<RewardGrantEntity>findByUserMissionId(UUID userMissionId);List<RewardGrantEntity>findByUserIdOrderByCreatedAtDesc(String userId);
    /** Les recompenses accordees a cette personne. Supprimees : aucune n'a de valeur monetaire -- rien dans le depot ne consomme mission.reward.granted, et commerce_promotion_usages est alimente par les promotions partenaires, jamais par une mission. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from RewardGrantEntity e where e.userId = :userId")
    int deleteByUserId(@org.springframework.data.repository.query.Param("userId") String userId);
}
