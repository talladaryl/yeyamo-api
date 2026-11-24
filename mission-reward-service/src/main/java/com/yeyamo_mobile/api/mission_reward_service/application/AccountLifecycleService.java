package com.yeyamo_mobile.api.mission_reward_service.application;

import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.mission_reward_service.infrastructure.persistence.FraudAlertRepository;
import com.yeyamo_mobile.api.mission_reward_service.infrastructure.persistence.RewardGrantRepository;
import com.yeyamo_mobile.api.mission_reward_service.infrastructure.persistence.UserMissionRepository;

/**
 * L'effacement des missions d'un compte supprime.
 *
 * <p>Deux familles :</p>
 * <ul>
 *   <li><strong>supprimees</strong> : les missions et les recompenses. Aucune
 *       recompense n'a de valeur monetaire -- rien dans le depot ne consomme
 *       {@code mission.reward.granted}, et {@code commerce_promotion_usages}
 *       est alimente par les promotions partenaires
 *       ({@code CommerceService.savePromotionUsage}), jamais par une
 *       mission ;</li>
 *   <li><strong>conservees</strong> : les alertes de fraude
 *       ({@code mission_fraud_alerts}), avec l'identifiant seul. Elles servent
 *       a la defense de la plateforme, et les effacer reviendrait a offrir une
 *       remise a zero du casier a qui supprime son compte.</li>
 * </ul>
 *
 * <p>Aucun masquage : rien ici n'est expose a un tiers.</p>
 */
@Service
public class AccountLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(AccountLifecycleService.class);

    private final UserMissionRepository missions;
    private final RewardGrantRepository grants;
    private final FraudAlertRepository fraudAlerts;

    public AccountLifecycleService(UserMissionRepository missions, RewardGrantRepository grants,
            FraudAlertRepository fraudAlerts) {
        this.missions = Objects.requireNonNull(missions, "UserMissionRepository est requis");
        this.grants = grants;
        this.fraudAlerts = fraudAlerts;
    }

    @Transactional
    public int erase(String userId) {
        if (userId == null || userId.isBlank()) return 0;
        // Les recompenses d'abord : elles referencent user_missions.
        int removedGrants = grants.deleteByUserId(userId);
        int removedMissions = missions.deleteByUserId(userId);
        log.info("event=MISSION_ACCOUNT_ERASED userId={} grants={} missions={} fraudAlertsKept={}",
                userId, removedGrants, removedMissions, fraudAlerts.count());
        return removedMissions;
    }
}
