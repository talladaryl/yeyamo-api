package com.yeyamo_mobile.api.gamification_service.application;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.BadgeRepository;
import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.CounterRepository;
import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.ProfileEntity;
import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.ProfileRepository;
import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.RewardRepository;
import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.StampRepository;
import com.yeyamo_mobile.api.gamification_service.infrastructure.persistence.XpLedgerRepository;

/**
 * Les trois transitions de la suppression de compte, cote jeu.
 *
 * <p>Ce service a besoin d'un masquage, contrairement a recommendation ou
 * mission-reward : {@code GET /leaderboard} est un classement que tout le monde
 * consulte, et il expose un {@code userId}. Une personne en attente de
 * suppression doit en disparaitre, sans rien perdre -- la reactivation la
 * remet a sa place, avec son experience intacte.</p>
 *
 * <p>A l'effacement, les six tables porteuses partent. {@code fraud_prevention_log}
 * est <strong>conserve</strong>, par coherence avec {@code mission_fraud_alerts} :
 * effacer un journal de fraude offrirait une remise a zero du casier a qui
 * supprime son compte. C'est un ecart assume par rapport a « gamification-service
 * : supprime », a confirmer.</p>
 */
@Service
public class AccountLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(AccountLifecycleService.class);

    private final ProfileRepository profiles;
    private final BadgeRepository badges;
    private final StampRepository stamps;
    private final CounterRepository counters;
    private final RewardRepository rewards;
    private final XpLedgerRepository ledger;

    public AccountLifecycleService(ProfileRepository profiles, BadgeRepository badges, StampRepository stamps,
            CounterRepository counters, RewardRepository rewards, XpLedgerRepository ledger) {
        this.profiles = Objects.requireNonNull(profiles, "ProfileRepository est requis");
        this.badges = badges;
        this.stamps = stamps;
        this.counters = counters;
        this.rewards = rewards;
        this.ledger = ledger;
    }

    /**
     * Suppression demandee : la personne quitte le classement et le rang.
     *
     * <p>Rien n'est detruit : son experience, ses badges et ses tampons
     * restent, et une reactivation la remet exactement a sa place.</p>
     *
     * @return vrai si l'etat a bien ete ecrit
     */
    @Transactional
    public boolean mask(String userId, Instant occurredAt) {
        return apply(userId, occurredAt, true);
    }

    /** Suppression annulee : retour au classement, a la place exacte. */
    @Transactional
    public boolean unmask(String userId, Instant occurredAt) {
        return apply(userId, occurredAt, false);
    }

    /**
     * Effacement : les six tables porteuses partent.
     *
     * <p>Absorbant sans drapeau : la ligne de profil disparait, donc un
     * evenement de masquage ou de demasquage arrive ensuite ne trouve plus rien
     * a changer.</p>
     *
     * @return le nombre de lignes d'experience supprimees
     */
    @Transactional
    public int erase(String userId) {
        if (userId == null || userId.isBlank()) return 0;
        int removedLedger = ledger.deleteByUserId(userId);
        int removedBadges = badges.deleteByUserId(userId);
        int removedStamps = stamps.deleteByUserId(userId);
        int removedCounters = counters.deleteByUserId(userId);
        int removedRewards = rewards.deleteByUserId(userId);
        int removedProfiles = profiles.deleteByUserId(userId);
        log.info("event=GAMIFICATION_ACCOUNT_ERASED userId={} ledger={} badges={} stamps={} counters={} "
                + "rewards={} profile={} fraudLogKept=true",
                userId, removedLedger, removedBadges, removedStamps, removedCounters, removedRewards,
                removedProfiles);
        return removedLedger;
    }

    /**
     * Ecrit l'etat de masquage, si cet evenement n'est pas perime.
     *
     * <p>Ceinture par-dessus la bretelle de la cle de partition : un evenement
     * anterieur au dernier applique est ignore. Pas de profil, rien a faire --
     * une personne sans experience n'apparait dans aucun classement.</p>
     */
    private boolean apply(String userId, Instant occurredAt, boolean deactivated) {
        if (userId == null || userId.isBlank()) return false;
        Optional<ProfileEntity> found = profiles.findByUserId(userId);
        if (found.isEmpty()) return false;

        ProfileEntity profile = found.get();
        Instant cursor = profile.getLifecycleEventAt();
        if (occurredAt != null && cursor != null && occurredAt.isBefore(cursor)) return false;

        profile.setDeactivated(deactivated);
        if (occurredAt != null) profile.setLifecycleEventAt(occurredAt);
        profiles.save(profile);
        return true;
    }
}
