package com.yeyamo_mobile.api.interaction_service.infrastructure.persistence;
import java.util.UUID;import org.springframework.data.jpa.repository.JpaRepository;
public interface SpringShareRepository extends JpaRepository<ShareEntity,UUID>{long countByPostId(UUID postId);
 /** Les publications que cette personne a partagees : sert a vider leur cache. */
 @org.springframework.data.jpa.repository.Query("select distinct s.postId from ShareEntity s where s.userId = :userId")
 java.util.List<UUID> findPostIdsSharedBy(@org.springframework.data.repository.query.Param("userId")String userId);
 @org.springframework.data.jpa.repository.Modifying
 @org.springframework.data.jpa.repository.Query("delete from ShareEntity s where s.userId = :userId")
 int deleteByUserId(@org.springframework.data.repository.query.Param("userId")String userId);}
