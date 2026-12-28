package com.yeyamo_mobile.api.notification_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.notification_service.domain.EmailPolicy;
import com.yeyamo_mobile.api.notification_service.infrastructure.messaging.UserActivityClient;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.PreferenceEntity;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.ReengagementStateEntity;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.ReengagementStateRepository;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.SpringNotificationRepository;
import com.yeyamo_mobile.api.notification_service.infrastructure.persistence.SpringPreferenceRepository;

/**
 * AP 3.2 - Le resume hebdomadaire, et ses cinq conditions.
 *
 * <p><strong>Ce qui manquait.</strong> Le resume existait deja, avec le delai
 * d'inactivite et le delai de repos. Trois choses lui manquaient :</p>
 * <ul>
 *   <li>l'HEURE. {@code @Scheduled(fixedDelayString = "...21600000")} : toutes les
 *       six heures, donc a une heure qui dependait du dernier redemarrage. Une
 *       personne pouvait recevoir son resume a 03:00.</li>
 *   <li>la SURETE A DEUX INSTANCES. Le code lisait l'etat, comparait la date, puis
 *       ecrivait. Deux instances lisaient la meme vieille date et envoyaient
 *       toutes les deux.</li>
 *   <li>l'INTERRUPTEUR. Refuser le resume imposait de couper {@code email_enabled},
 *       donc aussi la confirmation d'une reservation et l'alerte de securite.</li>
 * </ul>
 */
class WeeklyDigestOnlyForInactiveUsersTest {

    private static final String USER = "auth-4";
    private static final String ADDRESS = "voyageur@test.io";
    private static final Instant NOW = Instant.parse("2026-12-27T09:00:00Z");

    @Test
    @DisplayName("une personne inactive avec du non-lu recoit un resume")
    void anInactiveUserWithUnreadActivityGetsADigest() {
        Fixture fixture = new Fixture();
        fixture.withUnread("interaction.like.added", 3L, "messaging.message.sent", 2L);
        when(fixture.states.claimFirst(USER, NOW)).thenReturn(1);

        fixture.service().process(USER, NOW);

        verify(fixture.app).create(org.mockito.ArgumentMatchers.argThat(intent ->
                EmailPolicy.WEEKLY_DIGEST.equals(intent.eventType())
                        && intent.variables().get("summary").contains("3 mentions")
                        && intent.variables().get("summary").contains("2 nouveaux messages")));
    }

    @Test
    @DisplayName("sans notification non lue, rien ne part et le repos n'est pas consomme")
    void withoutUnreadActivityNothingIsSentAndNoCooldownIsBurned() {
        Fixture fixture = new Fixture();
        when(fixture.notifications.countMeaningfulUnread(eq(USER), any())).thenReturn(List.of());

        fixture.service().process(USER, NOW);

        verifyNoInteractions(fixture.app);
        /*
         * Le point important : on compte AVANT de prendre le droit d'envoyer.
         * L'inverse aurait consomme une semaine de repos pour un resume vide, et la
         * personne, redevenue active entre-temps, n'aurait rien recu la semaine
         * suivante non plus.
         */
        verify(fixture.states, never()).claimFirst(any(), any());
        verify(fixture.states, never()).claim(any(), any(), any());
    }

    @Test
    @DisplayName("l'interrupteur de Parametres > Notifications coupe le resume, pas les autres courriels")
    void theSettingsToggleStopsTheDigestOnly() {
        Fixture fixture = new Fixture();
        fixture.withUnread("social.followed", 4L);
        when(fixture.preference.isWeeklyDigestEnabled()).thenReturn(false);

        fixture.service().process(USER, NOW);

        verifyNoInteractions(fixture.app);
        // La confirmation d'une reservation, elle, continue : email_enabled est
        // toujours vrai, et c'est EmailPolicy qui gouverne ce chemin-la.
        assertTrue(EmailPolicy.allowsImmediateEmail("BOOKING_CONFIRMED"));
    }

    @Test
    @DisplayName("sans courriel active, rien ne part")
    void withoutEmailNothingIsSent() {
        Fixture fixture = new Fixture();
        fixture.withUnread("social.followed", 4L);
        when(fixture.preference.isEmailEnabled()).thenReturn(false);

        fixture.service().process(USER, NOW);

        verifyNoInteractions(fixture.app);
    }

    /**
     * Deux instances, un seul resume.
     *
     * <p>L'instance qui perd la course obtient 0 ligne de l'ecriture
     * conditionnelle, et se tait. C'est PostgreSQL qui arbitre, pas le code :
     * la seconde {@code UPDATE} attend le verrou de la premiere, puis reevalue
     * {@code lastSentAt < maintenant - 7 jours} sur la valeur deja ecrite.</p>
     */
    @Test
    @DisplayName("la seconde instance n'envoie rien")
    void theSecondInstanceSendsNothing() {
        Fixture fixture = new Fixture();
        fixture.withUnread("interaction.comment.created", 2L);
        when(fixture.states.findById(USER))
                .thenReturn(Optional.of(new ReengagementStateEntity(USER, NOW.minusSeconds(900_000))));
        when(fixture.states.claim(eq(USER), eq(NOW), any())).thenReturn(0);

        fixture.service().process(USER, NOW);

        verifyNoInteractions(fixture.app);
    }

    @Test
    @DisplayName("un resume deja envoye cette semaine ne repart pas")
    void aDigestSentThisWeekDoesNotRepeat() {
        Fixture fixture = new Fixture();
        fixture.withUnread("interaction.comment.created", 2L);
        // Envoye il y a une minute : la condition `lastSentAt < maintenant - 7 jours`
        // est fausse, l'ecriture ne touche aucune ligne.
        when(fixture.states.findById(USER))
                .thenReturn(Optional.of(new ReengagementStateEntity(USER, NOW.minusSeconds(60))));
        when(fixture.states.claim(eq(USER), eq(NOW), any())).thenReturn(0);

        fixture.service().process(USER, NOW);

        verifyNoInteractions(fixture.app);
    }

    /**
     * L'heure d'envoi, lue sur l'annotation elle-meme.
     *
     * <p>C'est la seule facon de le verifier sans demarrer un contexte Spring, et
     * c'est suffisant : si quelqu'un remet un {@code fixedDelay}, ce test tombe.</p>
     */
    @Test
    @DisplayName("le balayage part a 10:00, heure de Douala")
    void theScanRunsAtTenInDouala() throws NoSuchMethodException {
        Method scan = ReengagementDigestService.class.getMethod("scan");
        Scheduled scheduled = scan.getAnnotation(Scheduled.class);

        assertNotNull(scheduled, "le balayage n'est plus planifie");
        assertEquals("Africa/Douala", scheduled.zone(),
                "sans fuseau explicite, 10:00 serait l'heure du serveur, qui tourne en UTC");
        assertTrue(scheduled.cron().contains("0 0 10 * * *"),
                "l'heure attendue est 10:00 : " + scheduled.cron());
        assertTrue(scheduled.fixedDelayString().isEmpty(),
                "un fixedDelay enverrait a n'importe quelle heure selon le dernier redemarrage");
    }

    /* ---------------- montage ---------------- */

    private static final class Fixture {
        final UserActivityClient activity = mock(UserActivityClient.class);
        final SpringNotificationRepository notifications = mock(SpringNotificationRepository.class);
        final SpringPreferenceRepository preferences = mock(SpringPreferenceRepository.class);
        final ReengagementStateRepository states = mock(ReengagementStateRepository.class);
        final NotificationApplicationService app = mock(NotificationApplicationService.class);
        final PreferenceEntity preference = mock(PreferenceEntity.class);

        Fixture() {
            when(preference.isEmailEnabled()).thenReturn(true);
            when(preference.getEmailAddress()).thenReturn(ADDRESS);
            when(preference.isWeeklyDigestEnabled()).thenReturn(true);
            when(preferences.findById(USER)).thenReturn(Optional.of(preference));
            when(states.findById(USER)).thenReturn(Optional.empty());
            when(activity.inactive(any(), anyInt())).thenReturn(List.of(USER));
        }

        void withUnread(Object... typeThenCount) {
            List<Object[]> rows = new java.util.ArrayList<>();
            for (int index = 0; index < typeThenCount.length; index += 2) {
                rows.add(new Object[] { typeThenCount[index], typeThenCount[index + 1] });
            }
            when(notifications.countMeaningfulUnread(eq(USER), any())).thenReturn(rows);
        }

        ReengagementDigestService service() {
            return new ReengagementDigestService(activity, notifications, preferences, states, app,
                    new ObjectMapper(), true, 7, 7);
        }
    }
}
