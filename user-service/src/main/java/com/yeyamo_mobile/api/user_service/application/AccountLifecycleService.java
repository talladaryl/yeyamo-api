package com.yeyamo_mobile.api.user_service.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.user_service.domain.model.ProfileStatus;
import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;
import com.yeyamo_mobile.api.user_service.domain.port.UserProfileRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataBlockRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataFollowRepository;
import com.yeyamo_mobile.api.user_service.infrastructure.persistence.SpringDataMuteRepository;

/**
 * Les trois transitions de la suppression de compte, vues de user-service.
 *
 * <p>Masquer, revenir, effacer. Les trois sont <strong>rejouables</strong> : un
 * evenement redelivre par Kafka ne change rien et ne leve pas d'erreur, et un
 * profil deja efface n'est jamais ressuscite ni efface deux fois.</p>
 *
 * <p>Les trois depots Spring Data sont injectes directement, comme le fait deja
 * {@link SocialGraphService} dans ce service : la suppression des relations est
 * une operation d'ensemble, qui n'a pas d'equivalent dans le port du
 * domaine.</p>
 */
@Service
public class AccountLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(AccountLifecycleService.class);

    private final UserProfileRepository profiles;
    private final SpringDataFollowRepository follows;
    private final SpringDataBlockRepository blocks;
    private final SpringDataMuteRepository mutes;

    public AccountLifecycleService(UserProfileRepository profiles, SpringDataFollowRepository follows,
            SpringDataBlockRepository blocks, SpringDataMuteRepository mutes) {
        this.profiles = profiles;
        this.follows = follows;
        this.blocks = blocks;
        this.mutes = mutes;
    }

    /**
     * Suppression demandee : le profil disparait des recherches, des
     * suggestions, des listes d'abonnes et du resolveur d'identites.
     *
     * <p>Aucune donnee n'est detruite : les abonnements, les blocages et les
     * mises en sourdine restent en place, pour qu'une reactivation rende
     * exactement l'etat precedent.</p>
     */
    @Transactional
    public void maskForDeletion(String authUserId, Instant occurredAt) {
        profile(authUserId).ifPresent(profile -> {
            profile.maskForPendingDeletion(occurredAt);
            profiles.save(profile);
            log.info("event=PROFILE_MASKED_FOR_DELETION authUserId={} profileId={}", authUserId, profile.getId());
        });
    }

    /** Suppression annulee : retour exact a l'etat precedent. */
    @Transactional
    public void cancelDeletion(String authUserId, Instant occurredAt) {
        profile(authUserId).ifPresent(profile -> {
            profile.cancelPendingDeletion(occurredAt);
            profiles.save(profile);
            log.info("event=PROFILE_DELETION_CANCELLED authUserId={} profileId={}", authUserId, profile.getId());
        });
    }

    /**
     * Effacement definitif.
     *
     * <p>Le profil garde sa ligne et son identifiant — les commentaires, avis
     * et messages y renvoient — mais ne porte plus que
     * {@code "Compte supprime"}. Les relations sociales, elles, partent
     * vraiment, dans les deux sens.</p>
     */
    @Transactional
    public void erase(String authUserId, Instant occurredAt) {
        Optional<UserProfile> found = profile(authUserId);
        if (found.isEmpty()) {
            // Aucun profil : rien a effacer, et surtout rien a signaler. Un
            // compte peut etre supprime avant que sa projection n'arrive.
            log.info("event=PROFILE_ERASE_SKIPPED authUserId={} reason=NO_PROFILE", authUserId);
            return;
        }
        UserProfile profile = found.get();
        if (profile.getStatus() == ProfileStatus.DELETED) {
            log.info("event=PROFILE_ERASE_SKIPPED authUserId={} reason=ALREADY_DELETED", authUserId);
            return;
        }

        UUID profileId = profile.getId();
        int removedFollows = follows.deleteAllInvolving(profileId);
        int removedBlocks = blocks.deleteAllInvolving(profileId);
        int removedMutes = mutes.deleteAllInvolving(profileId);

        profile.delete(occurredAt);
        profiles.save(profile);

        log.info("event=PROFILE_ERASED authUserId={} profileId={} follows={} blocks={} mutes={}",
                authUserId, profileId, removedFollows, removedBlocks, removedMutes);
    }

    private Optional<UserProfile> profile(String authUserId) {
        if (authUserId == null || authUserId.isBlank()) return Optional.empty();
        return profiles.findByAuthUserId(authUserId);
    }
}
