package com.yeyamo_mobile.api.notification_service.application;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.notification_service.infrastructure.messaging.UserActivityClient;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.PreferenceEntity;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.ReengagementStateEntity;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.ReengagementStateRepository;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.SpringNotificationRepository;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.SpringPreferenceRepository;

/**
 * Le resume agrege, son delai de repos et son refus.
 *
 * <p><strong>AP 3.2 : ce qui a change ici.</strong> Le droit d'envoyer ne se
 * prend plus par {@code states.save(...)} apres une lecture, mais par une
 * ECRITURE CONDITIONNELLE -- {@code claimFirst} pour le tout premier resume,
 * {@code claim} ensuite. La raison est la production : avec deux instances,
 * lire-puis-ecrire envoyait le resume en double. Les assertions de ce test
 * portent donc desormais sur la prise du droit, et non sur un {@code save}.</p>
 *
 * <p>Les conditions elles-memes -- sept jours, non-lu, une fois par semaine,
 * 10:00 a Douala, l'interrupteur -- sont couvertes une a une par
 * {@code WeeklyDigestOnlyForInactiveUsersTest}.</p>
 */
class ReengagementDigestServiceTest {

    @Test
    void sendsOneAggregatedDigestAndHonorsCooldownAndOptOut() {
        var activity = mock(UserActivityClient.class);
        var notifications = mock(SpringNotificationRepository.class);
        var preferences = mock(SpringPreferenceRepository.class);
        var states = mock(ReengagementStateRepository.class);
        var app = mock(NotificationApplicationService.class);
        var service = new ReengagementDigestService(activity, notifications, preferences, states, app,
                new ObjectMapper(), true, 7, 7);

        var pref = mock(PreferenceEntity.class);
        when(pref.isEmailEnabled()).thenReturn(true);
        when(pref.getEmailAddress()).thenReturn("u@test.io");
        when(pref.isWeeklyDigestEnabled()).thenReturn(true);
        when(preferences.findById("u")).thenReturn(Optional.of(pref));
        when(notifications.countMeaningfulUnread(eq("u"), any())).thenReturn(List.<Object[]>of(
                new Object[] { "interaction.like.added", 3L },
                new Object[] { "messaging.message.sent", 2L }));

        Instant now = Instant.parse("2026-10-02T10:00:00Z");
        when(states.claimFirst("u", now)).thenReturn(1);

        service.process("u", now);

        verify(app).create(argThat(intent ->
                intent.variables().get("summary").contains("3 mentions")
                        && intent.variables().get("summary").contains("2 nouveaux messages")));
        verify(states).claimFirst("u", now);

        // Le delai de repos : un resume envoye il y a une minute fait echouer
        // l'ecriture conditionnelle, qui ne touche aucune ligne.
        reset(app);
        when(states.findById("u"))
                .thenReturn(Optional.of(new ReengagementStateEntity("u", now.minusSeconds(60))));
        when(states.claim(eq("u"), eq(now), any())).thenReturn(0);
        service.process("u", now);
        verifyNoInteractions(app);

        // Le refus : courriel coupe, rien ne part.
        when(pref.isEmailEnabled()).thenReturn(false);
        when(states.findById("u")).thenReturn(Optional.empty());
        service.process("u", now);
        verifyNoInteractions(app);
    }

    @Test
    void emptyActivitySendsNothing() {
        var notifications = mock(SpringNotificationRepository.class);
        var preferences = mock(SpringPreferenceRepository.class);
        var pref = mock(PreferenceEntity.class);
        when(pref.isEmailEnabled()).thenReturn(true);
        when(pref.getEmailAddress()).thenReturn("u@test.io");
        when(pref.isWeeklyDigestEnabled()).thenReturn(true);
        when(preferences.findById("u")).thenReturn(Optional.of(pref));
        when(notifications.countMeaningfulUnread(eq("u"), any())).thenReturn(List.of());
        var app = mock(NotificationApplicationService.class);

        new ReengagementDigestService(mock(UserActivityClient.class), notifications, preferences,
                mock(ReengagementStateRepository.class), app, new ObjectMapper(), true, 7, 7)
                .process("u", Instant.now());

        verifyNoInteractions(app);
    }
}
