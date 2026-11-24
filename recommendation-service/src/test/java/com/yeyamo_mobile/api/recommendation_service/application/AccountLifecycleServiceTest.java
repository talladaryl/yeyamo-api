package com.yeyamo_mobile.api.recommendation_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.AdventurePlanRepository;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.PreferenceEntity;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.PreferenceRepository;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.RecommendationFeedbackRepository;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.SignalRepository;

/** L'effacement des données de recommandation d'un compte supprimé. */
class AccountLifecycleServiceTest {

    private static final String USER = "user-42";

    private PreferenceRepository preferences;
    private SignalRepository signals;
    private RecommendationFeedbackRepository feedback;
    private AdventurePlanRepository plans;
    private AccountLifecycleService service;

    @BeforeEach
    void setup() {
        preferences = mock(PreferenceRepository.class);
        signals = mock(SignalRepository.class);
        feedback = mock(RecommendationFeedbackRepository.class);
        plans = mock(AdventurePlanRepository.class);
        when(signals.deleteByUserId(anyString())).thenReturn(12);
        when(feedback.deleteByUserId(anyString())).thenReturn(3);
        when(plans.deleteByUserId(anyString())).thenReturn(1);
        when(preferences.findByUserId(anyString())).thenReturn(Optional.empty());
        service = new AccountLifecycleService(preferences, signals, feedback, plans);
    }

    @Test
    void everythingOfThisPersonIsRemoved() {
        PreferenceEntity row = new PreferenceEntity();
        when(preferences.findByUserId(USER)).thenReturn(Optional.of(row));

        assertEquals(17, service.erase(USER));

        verify(plans).deleteByUserId(USER);
        verify(feedback).deleteByUserId(USER);
        verify(signals).deleteByUserId(USER);
        // Chargement puis delete(entity), et non un delete en masse :
        // PreferenceEntity porte trois @ElementCollection qu'un delete JPQL ne
        // cascade pas — il laisserait des lignes orphelines.
        verify(preferences).delete(row);
    }

    @Test
    void aPersonWithoutPreferencesIsHandled() {
        assertEquals(16, service.erase(USER));
        verify(preferences, never()).delete(any(PreferenceEntity.class));
    }

    @Test
    void aBlankIdentifierTouchesNothing() {
        assertEquals(0, service.erase(null));
        assertEquals(0, service.erase("   "));
        verify(signals, never()).deleteByUserId(anyString());
    }

    @Test
    void replayingIsHarmless() {
        // Quatre « delete ... where » : rejouer sur un ensemble vide ne fait
        // rien et ne lève rien.
        when(signals.deleteByUserId(USER)).thenReturn(12, 0);
        when(feedback.deleteByUserId(USER)).thenReturn(3, 0);
        when(plans.deleteByUserId(USER)).thenReturn(1, 0);

        assertEquals(16, service.erase(USER));
        assertEquals(0, service.erase(USER));
    }
}
