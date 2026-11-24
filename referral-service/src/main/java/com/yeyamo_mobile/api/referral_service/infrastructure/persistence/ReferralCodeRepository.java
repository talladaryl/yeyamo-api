package com.yeyamo_mobile.api.referral_service.infrastructure.persistence;import java.util.*;import org.springframework.data.jpa.repository.*;import org.springframework.data.repository.query.Param;import jakarta.persistence.LockModeType;
public interface ReferralCodeRepository extends JpaRepository<ReferralCodeEntity,UUID>{Optional<ReferralCodeEntity>findByCodeIgnoreCase(String code);List<ReferralCodeEntity>findByOwnerUserIdOrderByCreatedAtDesc(String owner);@Lock(LockModeType.PESSIMISTIC_WRITE)@Query("select c from ReferralCodeEntity c where upper(c.code)=upper(:code)")Optional<ReferralCodeEntity>findLockedByCode(@Param("code")String code);
    /** Les codes de parrainage de cette personne, pour les desactiver. */
    @org.springframework.data.jpa.repository.Query("select e from ReferralCodeEntity e where e.ownerUserId = :userId")
    java.util.List<com.yeyamo_mobile.api.referral_service.infrastructure.persistence.ReferralCodeEntity> findByOwnerUserId(@org.springframework.data.repository.query.Param("userId") String userId);
}
