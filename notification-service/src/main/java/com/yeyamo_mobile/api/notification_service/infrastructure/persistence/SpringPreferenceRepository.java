package com.yeyamo_mobile.api.notification_service.infrastructure.persistence;
import org.springframework.data.jpa.repository.JpaRepository;public interface SpringPreferenceRepository extends JpaRepository<PreferenceEntity,String>{
 /** Les preferences de notification de cette personne. */
 @org.springframework.data.jpa.repository.Modifying
 @org.springframework.data.jpa.repository.Query("delete from PreferenceEntity p where p.userId = :userId")
 int deleteByUserId(@org.springframework.data.repository.query.Param("userId")String userId);
}
