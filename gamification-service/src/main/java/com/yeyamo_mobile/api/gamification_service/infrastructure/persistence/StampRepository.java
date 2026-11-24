package com.yeyamo_mobile.api.gamification_service.infrastructure.persistence;import java.util.*;import org.springframework.data.jpa.repository.JpaRepository;public interface StampRepository extends JpaRepository<StampEntity,UUID>{boolean existsByUserIdAndDestinationId(String user,String destination);List<StampEntity>findByUserIdOrderByStampedAtDesc(String user);
 /** Les tampons de passeport de cette personne. */
 @org.springframework.data.jpa.repository.Modifying
 @org.springframework.data.jpa.repository.Query("delete from StampEntity e where e.userId = :userId")
 int deleteByUserId(@org.springframework.data.repository.query.Param("userId")String userId);
}
