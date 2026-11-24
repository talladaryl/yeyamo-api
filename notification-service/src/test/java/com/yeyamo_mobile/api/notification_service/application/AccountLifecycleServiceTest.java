package com.yeyamo_mobile.api.notification_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.ReengagementStateRepository;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.SpringDevicePushTokenRepository;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.SpringNotificationRepository;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.SpringPreferenceRepository;

/**
 * La suppression de compte, côté notifications.
 *
 * <p>Ce service est le seul où la demande de suppression <strong>détruit</strong>
 * quelque chose tout de suite : les jetons de notification poussée. Le §2 des
 * règles fonctionnelles l'exige, et ces tests le fixent — y compris le fait que
 * l'annulation ne les recrée pas.</p>
 */
class AccountLifecycleServiceTest {

    private static final String USER = "user-42";

    private SpringDevicePushTokenRepository pushTokens;
    private SpringPreferenceRepository preferences;
    private SpringNotificationRepository notifications;
    private ReengagementStateRepository reengagement;
    private AccountLifecycleService service;

    @BeforeEach
    void setup() {
        pushTokens = mock(SpringDevicePushTokenRepository.class);
        preferences = mock(SpringPreferenceRepository.class);
        notifications = mock(SpringNotificationRepository.class);
        reengagement = mock(ReengagementStateRepository.class);

        when(pushTokens.deleteByUserId(anyString())).thenReturn(2);
        when(preferences.deleteByUserId(anyString())).thenReturn(1);
        when(notifications.deleteByRecipientId(anyString())).thenReturn(17);
        when(reengagement.deleteByUserId(anyString())).thenReturn(1);

        service = new AccountLifecycleService(pushTokens, preferences, notifications, reengagement);
    }

    @Test
    void theRequestRevokesThePushTokensImmediately() {
        assertEquals(2, service.revokePushTokens(USER));

        verify(pushTokens).deleteByUserId(USER);
        // Et rien d'autre : les notifications reçues et les préférences
        // survivent au délai de grâce.
        verify(notifications, never()).deleteByRecipientId(anyString());
        verify(preferences, never()).deleteByUserId(anyString());
    }

    @Test
    void cancellingRecreatesNothing() {
        service.revokePushTokens(USER);

        service.cancelDeletion(USER);

        // Un jeton poussée appartient à un appareil, pas à une base :
        // l'application en réenregistre un à la connexion.
        verify(pushTokens, times(1)).deleteByUserId(USER);
    }

    @Test
    void erasureRemovesEverythingOfThisPerson() {
        assertEquals(17, service.erase(USER));

        verify(pushTokens).deleteByUserId(USER);
        verify(preferences).deleteByUserId(USER);
        verify(notifications).deleteByRecipientId(USER);
        verify(reengagement).deleteByUserId(USER);
    }

    @Test
    void aBlankIdentifierTouchesNothing() {
        assertEquals(0, service.revokePushTokens(null));
        assertEquals(0, service.revokePushTokens("   "));
        assertEquals(0, service.erase(null));

        verify(pushTokens, never()).deleteByUserId(anyString());
        verify(notifications, never()).deleteByRecipientId(anyString());
    }

    @Test
    void replayingIsHarmless() {
        // Les quatre opérations sont des « delete ... where » : rejouer un
        // événement sur un ensemble déjà vide ne fait rien et ne lève rien.
        when(pushTokens.deleteByUserId(USER)).thenReturn(2, 0);
        when(notifications.deleteByRecipientId(USER)).thenReturn(17, 0);

        assertEquals(17, service.erase(USER));
        assertEquals(0, service.erase(USER));
    }
}
