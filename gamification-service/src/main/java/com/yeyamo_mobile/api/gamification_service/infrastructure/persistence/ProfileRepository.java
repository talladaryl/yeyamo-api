package com.yeyamo_mobile.api.gamification_service.infrastructure.persistence;import java.util.*;import jakarta.persistence.LockModeType;import org.springframework.data.domain.Pageable;import org.springframework.data.jpa.repository.*;public interface ProfileRepository extends JpaRepository<ProfileEntity,String>{@Lock(LockModeType.PESSIMISTIC_WRITE)Optional<ProfileEntity>findLockedByUserId(String userId);/**
  * Le classement public, sans les comptes en attente de suppression.
  *
  * <p>Le nom est conserve pour ne pas toucher aux appelants, mais la requete
  * est desormais explicite : un compte desactive ne doit pas figurer dans un
  * classement que tout le monde consulte.</p>
  */
 @org.springframework.data.jpa.repository.Query("select p from ProfileEntity p where p.deactivated = false "
   +"order by p.totalXp desc, p.userId asc")
 List<ProfileEntity>findAllByOrderByTotalXpDescUserIdAsc(Pageable pageable);
 /** Le rang doit compter la meme population que le classement. */
 @org.springframework.data.jpa.repository.Query("select count(p) from ProfileEntity p where p.deactivated = false and p.totalXp > :totalXp")
 long countByTotalXpGreaterThan(@org.springframework.data.repository.query.Param("totalXp")long totalXp);
 /** Les profils de cette personne, pour le cycle de vie du compte. */
 Optional<ProfileEntity>findByUserId(String userId);
 @org.springframework.data.jpa.repository.Modifying
 @org.springframework.data.jpa.repository.Query("delete from ProfileEntity p where p.userId = :userId")
 int deleteByUserId(@org.springframework.data.repository.query.Param("userId")String userId);}
