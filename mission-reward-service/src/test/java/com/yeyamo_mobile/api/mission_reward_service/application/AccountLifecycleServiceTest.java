package com.yeyamo_mobile.api.mission_reward_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import com.yeyamo_mobile.api.mission_reward_service.infrastructure.persistence.FraudAlertRepository;
import com.yeyamo_mobile.api.mission_reward_service.infrastructure.persistence.RewardGrantRepository;
import com.yeyamo_mobile.api.mission_reward_service.infrastructure.persistence.UserMissionRepository;

/** L'effacement des missions d'un compte supprimé. */
class AccountLifecycleServiceTest {

    private static final String USER = "user-42";

    private UserMissionRepository missions;
    private RewardGrantRepository grants;
    private FraudAlertRepository fraudAlerts;
    private AccountLifecycleService service;

    @BeforeEach
    void setup() {
        missions = mock(UserMissionRepository.class);
        grants = mock(RewardGrantRepository.class);
        fraudAlerts = mock(FraudAlertRepository.class);
        when(missions.deleteByUserId(anyString())).thenReturn(4);
        when(grants.deleteByUserId(anyString())).thenReturn(2);
        when(fraudAlerts.count()).thenReturn(1L);
        service = new AccountLifecycleService(missions, grants, fraudAlerts);
    }

    @Test
    void rewardsGoBeforeMissionsBecauseTheyReferenceThem() {
        service.erase(USER);

        // mission_reward_grants.user_mission_id REFERENCES user_missions(id)
        // SANS ON DELETE CASCADE : l'ordre inverse violerait la clé étrangère.
        InOrder order = inOrder(grants, missions);
        order.verify(grants).deleteByUserId(USER);
        order.verify(missions).deleteByUserId(USER);
    }

    @Test
    void fraudAlertsAreNeverDeleted() {
        assertEquals(4, service.erase(USER));

        // Conservées, comme vous l'avez arbitré : les effacer offrirait une
        // remise à zéro du casier à qui supprime son compte.
        verify(fraudAlerts, never()).deleteAll();
        verify(fraudAlerts).count();
    }

    @Test
    void aBlankIdentifierTouchesNothing() {
        assertEquals(0, service.erase(null));
        verify(missions, never()).deleteByUserId(anyString());
    }

    @Test
    void replayingIsHarmless() {
        when(missions.deleteByUserId(USER)).thenReturn(4, 0);
        when(grants.deleteByUserId(USER)).thenReturn(2, 0);

        assertEquals(4, service.erase(USER));
        assertEquals(0, service.erase(USER));
    }
}
