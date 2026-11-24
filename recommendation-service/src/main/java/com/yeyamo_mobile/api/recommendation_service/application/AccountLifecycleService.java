package com.yeyamo_mobile.api.recommendation_service.application;

import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.AdventurePlanRepository;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.PreferenceRepository;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.RecommendationFeedbackRepository;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.SignalRepository;

/**
 * L'effacement des donnees de recommandation d'un compte supprime.
 *
 * <p><strong>Aucun masquage</strong>, et ce n'est pas un oubli : rien ici n'est
 * expose a un tiers. Les preferences, les signaux, les avis et les plans
 * d'aventure ne sont lus que par leur proprietaire, et il n'a plus de session
 * pendant le delai de grace. Seul {@code user.deleted} agit.</p>
 *
 * <p>Rejouable : quatre {@code delete ... where}, sans effet sur un ensemble
 * deja vide.</p>
 */
@Service
public class AccountLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(AccountLifecycleService.class);

    private final PreferenceRepository preferences;
    private final SignalRepository signals;
    private final RecommendationFeedbackRepository feedback;
    private final AdventurePlanRepository plans;

    public AccountLifecycleService(PreferenceRepository preferences, SignalRepository signals,
            RecommendationFeedbackRepository feedback, AdventurePlanRepository plans) {
        this.preferences = Objects.requireNonNull(preferences, "PreferenceRepository est requis");
        this.signals = signals;
        this.feedback = feedback;
        this.plans = plans;
    }

    @Transactional
    public int erase(String userId) {
        if (userId == null || userId.isBlank()) return 0;
        int removedPlans = plans.deleteByUserId(userId);
        int removedFeedback = feedback.deleteByUserId(userId);
        int removedSignals = signals.deleteByUserId(userId);
        // Chargement puis suppression de l'entite, et non un delete en masse :
        // PreferenceEntity porte trois @ElementCollection, qu'un delete JPQL ne
        // cascade pas. Hibernate retire les lignes de collection a cette
        // occasion.
        int removedPreferences = preferences.findByUserId(userId).map(row -> {
            preferences.delete(row);
            return 1;
        }).orElse(0);
        log.info("event=RECOMMENDATION_ACCOUNT_ERASED userId={} plans={} feedback={} signals={} preferences={}",
                userId, removedPlans, removedFeedback, removedSignals, removedPreferences);
        return removedPreferences + removedSignals + removedFeedback + removedPlans;
    }
}
