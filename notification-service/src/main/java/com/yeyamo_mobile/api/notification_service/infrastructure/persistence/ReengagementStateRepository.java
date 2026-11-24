package com.yeyamo_mobile.api.notification_service.infrastructure.persistence;
import org.springframework.data.jpa.repository.JpaRepository;
public interface ReengagementStateRepository extends JpaRepository<ReengagementStateEntity,String>{
 /** L'etat des relances de cette personne. */
 @org.springframework.data.jpa.repository.Modifying
 @org.springframework.data.jpa.repository.Query("delete from ReengagementStateEntity s where s.userId = :userId")
 int deleteByUserId(@org.springframework.data.repository.query.Param("userId")String userId);
}
