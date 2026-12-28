package com.yeyamo_mobile.api.notification_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.yeyamo_mobile.api.notification_service.application.port.DeliveryRepositoryPort;
import com.yeyamo_mobile.api.notification_service.application.port.DevicePushTokenRepositoryPort;
import com.yeyamo_mobile.api.notification_service.application.port.NotificationRepositoryPort;
import com.yeyamo_mobile.api.notification_service.application.port.PreferenceRepositoryPort;
import com.yeyamo_mobile.api.notification_service.application.port.TemplatePort;
import com.yeyamo_mobile.api.notification_service.domain.Delivery;
import com.yeyamo_mobile.api.notification_service.domain.EmailPolicy;
import com.yeyamo_mobile.api.notification_service.domain.NotificationChannel;
import com.yeyamo_mobile.api.notification_service.domain.NotificationPreference;
import com.yeyamo_mobile.api.notification_service.domain.RenderedTemplate;

/**
 * AP 3.2 - Un courriel immediat, et seulement pour ce qui le merite.
 *
 * <p><strong>Ce que faisait le code.</strong>
 * {@code NotificationApplicationService.create} bouclait sur
 * {@code NotificationChannel.values()} et creait une livraison pour TOUT canal
 * active. Une personne ayant coche \u00ab E-mails \u00bb recevait donc un courriel pour
 * chaque mention J'aime, chaque reponse, chaque abonnement et chaque message
 * prive. Au-dela du desagrement, c'est le chemin le plus court vers le dossier
 * des indesirables -- et le courriel qui compte vraiment, le code a usage unique,
 * y tomberait avec les autres.</p>
 *
 * <p><strong>Ou se trouve le code a usage unique.</strong> Pas ici.
 * {@code auth-service.EmailService} l'envoie directement, sans passer par
 * notification-service : la porte posee ici ne le concerne donc pas, et ne peut
 * pas le bloquer. C'est verifie plus bas en lisant la liste blanche, qui ne cite
 * aucun type de code.</p>
 */
class EmailSentOnlyForAllowedTypesTest {

    private static final String EMAIL = "voyageur@test.io";

    @Test
    @DisplayName("une confirmation de reservation part bien par courriel")
    void aBookingConfirmationIsEmailed() {
        Set<NotificationChannel> channels = channelsFor("BOOKING_CONFIRMED");

        assertTrue(channels.contains(NotificationChannel.EMAIL),
                "la confirmation d'une reservation doit partir par courriel");
        assertTrue(channels.contains(NotificationChannel.IN_APP));
    }

    @Test
    @DisplayName("un changement de mot de passe part bien par courriel")
    void anAccountSecurityEventIsEmailed() {
        assertTrue(channelsFor("user.password_changed").contains(NotificationChannel.EMAIL));
    }

    @Test
    @DisplayName("une mention J'aime ne part PAS par courriel, mais reste dans l'application")
    void aLikeIsNotEmailedButStillAppears() {
        Set<NotificationChannel> channels = channelsFor("interaction.like.added");

        assertFalse(channels.contains(NotificationChannel.EMAIL),
                "une mention J'aime ne doit jamais declencher de courriel");
        assertTrue(channels.contains(NotificationChannel.IN_APP),
                "elle doit rester visible dans l'application");
    }

    @Test
    @DisplayName("un message prive ne part pas par courriel")
    void aPrivateMessageIsNotEmailed() {
        assertFalse(channelsFor("messaging.message.sent").contains(NotificationChannel.EMAIL));
    }

    @Test
    @DisplayName("un nouvel abonne ne part pas par courriel")
    void aNewFollowerIsNotEmailed() {
        assertFalse(channelsFor("social.followed").contains(NotificationChannel.EMAIL));
    }

    /**
     * La liste blanche est une correspondance EXACTE.
     *
     * <p>Un {@code startsWith} aurait laisse passer tout type commencant par
     * {@code BOOKING_CONFIRMED}, dont un hypothetique
     * {@code BOOKING_CONFIRMED_REMINDER}. C'est exactement ce genre d'heritage
     * involontaire qui ramene le spam par la fenetre.</p>
     */
    @Test
    @DisplayName("un type voisin n'herite d'aucune autorisation")
    void aNeighbouringTypeInheritsNothing() {
        assertTrue(EmailPolicy.allowsImmediateEmail("BOOKING_CONFIRMED"));
        assertFalse(EmailPolicy.allowsImmediateEmail("BOOKING_CONFIRMED_REMINDER"));
        assertFalse(EmailPolicy.allowsImmediateEmail("BOOKING"));
        assertFalse(EmailPolicy.allowsImmediateEmail(null));
    }

    /**
     * Le resume hebdomadaire passe la porte, mais n'est pas un courriel immediat.
     *
     * <p>C'est la seule exception que 3.2 autorise, et elle est conditionnee
     * ailleurs : sept jours sans activite, des notifications non lues, au plus un
     * par sept jours. Voir {@code WeeklyDigestOnlyForInactiveUsersTest}.</p>
     */
    @Test
    @DisplayName("le resume hebdomadaire est autorise, mais pas comme courriel immediat")
    void theWeeklyDigestIsAllowedButNotImmediate() {
        assertTrue(EmailPolicy.allowsEmail(EmailPolicy.WEEKLY_DIGEST));
        assertFalse(EmailPolicy.allowsImmediateEmail(EmailPolicy.WEEKLY_DIGEST),
                "le resume n'est pas un courriel immediat : c'est l'exception hebdomadaire");
    }

    @Test
    @DisplayName("la preference reste souveraine : courriel coupe, rien ne part")
    void thePreferenceStillWins() {
        Set<NotificationChannel> channels = channelsFor("BOOKING_CONFIRMED", false);

        assertFalse(channels.contains(NotificationChannel.EMAIL),
                "la porte de 3.2 ne peut qu'en refuser davantage, jamais en autoriser");
        assertTrue(channels.contains(NotificationChannel.IN_APP));
    }

    /* ---------------- montage ---------------- */

    private static Set<NotificationChannel> channelsFor(String notificationType) {
        return channelsFor(notificationType, true);
    }

    /**
     * Les canaux pour lesquels une livraison est creee.
     *
     * <p>Le compte a {@code inApp} et {@code email} actives, et la notification
     * poussee coupee faute de jeton -- c'est le cas le plus courant en
     * production.</p>
     */
    private static Set<NotificationChannel> channelsFor(String notificationType, boolean emailEnabled) {
        var notifications = mock(NotificationRepositoryPort.class);
        var preferences = mock(PreferenceRepositoryPort.class);
        var templates = mock(TemplatePort.class);
        var deliveries = mock(DeliveryRepositoryPort.class);
        var devices = mock(DevicePushTokenRepositoryPort.class);

        UUID event = UUID.randomUUID();
        when(notifications.exists(eq(event), anyString())).thenReturn(false);
        when(preferences.find("u1")).thenReturn(Optional.of(new NotificationPreference(
                "u1", true, emailEnabled, false, EMAIL, null, "fr", true, Instant.now())));
        when(templates.render(anyString(), any(), anyString(), anyMap()))
                .thenReturn(new RenderedTemplate("Titre lisible", "Un corps lisible."));
        when(notifications.save(any())).thenAnswer(call -> call.getArgument(0));
        when(deliveries.save(any())).thenAnswer(call -> call.getArgument(0));
        when(devices.findEnabledByUserId(anyString())).thenReturn(List.of());

        new NotificationApplicationService(notifications, preferences, templates, deliveries, devices)
                .create(new NotificationIntent(event, notificationType, "u1", EMAIL,
                        Map.of("bookingId", "b1"), "{}"));

        ArgumentCaptor<Delivery> captor = ArgumentCaptor.forClass(Delivery.class);
        verify(deliveries, org.mockito.Mockito.atLeast(0)).save(captor.capture());
        return captor.getAllValues().stream().map(Delivery::channel).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("la liste blanche ne contient aucun type de code a usage unique")
    void theWhitelistCarriesNoOneTimeCode() {
        for (String suspicious : List.of("OTP", "otp", "code", "VERIFICATION", "PASSWORD_RESET")) {
            assertFalse(EmailPolicy.allowsImmediateEmail(suspicious),
                    suspicious + " ne doit pas passer par notification-service : "
                            + "auth-service envoie les codes directement");
        }
        assertEquals(false, EmailPolicy.allowsEmail("default"));
    }
}
