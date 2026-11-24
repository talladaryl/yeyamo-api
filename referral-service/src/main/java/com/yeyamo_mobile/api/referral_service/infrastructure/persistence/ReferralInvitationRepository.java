package com.yeyamo_mobile.api.referral_service.infrastructure.persistence;import java.util.*;import org.springframework.data.jpa.repository.JpaRepository;import com.yeyamo_mobile.api.referral_service.domain.InvitationStatus;
public interface ReferralInvitationRepository extends JpaRepository<ReferralInvitationEntity,UUID>{Optional<ReferralInvitationEntity>findFirstByEmailHashAndStatusOrderByCreatedAtAsc(String hash,InvitationStatus status);boolean existsByInviterUserIdAndEmailHash(String inviter,String hash);List<ReferralInvitationEntity>findByInviterUserIdOrderByCreatedAtDesc(String inviter);
    /**
     * Detache cette personne des invitations qu'elle a acceptees.
     *
     * <p>{@code invited_user_id} est nullable, contrairement a
     * {@code inviter_user_id} : seule cette moitie peut etre anonymisee sans
     * casser la ligne, qui appartient aussi a l'invitant.</p>
     */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update ReferralInvitationEntity e set e.invitedUserId = null where e.invitedUserId = :userId")
    int detachInvitedUser(@org.springframework.data.repository.query.Param("userId") String userId);
}
