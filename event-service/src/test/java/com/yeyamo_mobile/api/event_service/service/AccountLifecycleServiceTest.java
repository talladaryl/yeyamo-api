package com.yeyamo_mobile.api.event_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.yeyamo_mobile.api.event_service.dto.EventStatusRequest;
import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.RegistrationStatus;
import com.yeyamo_mobile.api.event_service.models.DeactivatedOwner;
import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.models.EventRegistration;
import com.yeyamo_mobile.api.event_service.repository.DeactivatedOwnerRepository;
import com.yeyamo_mobile.api.event_service.repository.EventCreateIdempotencyRepository;
import com.yeyamo_mobile.api.event_service.repository.EventInvitationRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRegistrationRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRepository;

/**
 * Les trois transitions de la suppression de compte, côté sorties.
 *
 * <p>Le point à tenir : l'effacement réutilise les <strong>chemins
 * existants</strong> — {@code unregister} pour les participations,
 * {@code updateStatus(CANCELLED)} pour les sorties créées — et non des
 * suppressions directes. C'est ce qui garantit que les compteurs sont
 * décrémentés et que les participants sont prévenus.</p>
 */
class AccountLifecycleServiceTest {

    private static final String USER = "user-42";
    private static final Instant NOW = Instant.parse("2026-11-17T10:00:00Z");

    private static Instant later(int minutes) {
        return NOW.plusSeconds(minutes * 60L);
    }

    private final Map<String, DeactivatedOwner> rows = new HashMap<>();

    private DeactivatedOwnerRepository lifecycles;
    private EventRepository events;
    private EventRegistrationRepository registrations;
    private EventInvitationRepository invitations;
    private EventCreateIdempotencyRepository idempotency;
    private EventService eventService;
    private AccountLifecycleService service;

    @BeforeEach
    void setup() {
        rows.clear();
        lifecycles = mock(DeactivatedOwnerRepository.class);
        events = mock(EventRepository.class);
        registrations = mock(EventRegistrationRepository.class);
        invitations = mock(EventInvitationRepository.class);
        idempotency = mock(EventCreateIdempotencyRepository.class);
        eventService = mock(EventService.class);

        when(lifecycles.findById(anyString()))
                .thenAnswer(call -> Optional.ofNullable(rows.get(call.<String>getArgument(0))));
        when(lifecycles.save(any(DeactivatedOwner.class))).thenAnswer(call -> {
            DeactivatedOwner row = call.getArgument(0);
            rows.put(row.getUserId(), row);
            return row;
        });
        when(registrations.findUpcomingOf(anyString(), any(), any())).thenReturn(List.of());
        when(events.findUpcomingByOwner(anyString(), any())).thenReturn(List.of());
        when(invitations.deleteByUserIdOrInvitedBy(anyString())).thenReturn(2);
        when(idempotency.deleteByOwnerUserId(anyString())).thenReturn(1);

        service = new AccountLifecycleService(lifecycles, events, registrations, invitations, idempotency,
                eventService);
    }

    // ---- masquage ---------------------------------------------------------

    @Test
    void maskingHidesWithoutCancellingAnything() {
        assertTrue(service.mask(USER, NOW));

        assertTrue(rows.get(USER).isMasked());
        assertFalse(rows.get(USER).isErased());
        // Rien n'est annulé pendant le délai de grâce : une réactivation doit
        // rendre les participations intactes.
        verify(eventService, never()).unregister(any(), anyString());
        verify(eventService, never()).updateStatus(any(), any(), any(), anyString(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    void cancellingRestoresVisibility() {
        service.mask(USER, NOW);
        assertTrue(service.unmask(USER, later(5)));
        assertFalse(rows.get(USER).isMasked());
    }

    @Test
    void aBlankIdentifierIsRefused() {
        assertFalse(service.mask(null, NOW));
        assertEquals(0, service.erase("   ", null, NOW));
        assertTrue(rows.isEmpty());
    }

    // ---- ordre des événements ---------------------------------------------

    @Test
    void aLateDeletionRequestNeverRemasksAReactivatedAccount() {
        service.mask(USER, NOW);
        service.unmask(USER, later(5));

        assertFalse(service.mask(USER, NOW));

        assertFalse(rows.get(USER).isMasked());
    }

    @Test
    void erasureIsAbsorbing() {
        service.erase(USER, null, later(2));

        assertFalse(service.unmask(USER, later(99)));
        assertTrue(rows.get(USER).isErased());
        // Contrairement aux commentaires et aux messages, une sortie n'appartient
        // pas à la conversation des autres : la personne reste masquée.
        assertTrue(rows.get(USER).isMasked());
    }

    // ---- effacement -------------------------------------------------------

    @Test
    void upcomingRegistrationsGoThroughTheExistingUnregisterPath() {
        UUID eventId = UUID.randomUUID();
        when(registrations.findUpcomingOf(eq(USER), eq(RegistrationStatus.CANCELLED), any()))
                .thenReturn(List.of(registration(eventId)));

        service.erase(USER, "corr-1", later(2));

        // Le chemin existant décrémente registeredCount et prévient
        // l'organisateur : une suppression directe ne ferait ni l'un ni l'autre.
        verify(eventService).unregister(eventId, USER);
    }

    @Test
    void upcomingOwnedOutingsAreCancelledThroughTheExistingPath() {
        Event owned = event();
        when(events.findUpcomingByOwner(eq(USER), any())).thenReturn(List.of(owned));

        assertEquals(1, service.erase(USER, "corr-1", later(2)));

        ArgumentCaptor<EventStatusRequest> request = ArgumentCaptor.forClass(EventStatusRequest.class);
        verify(eventService).updateStatus(eq(owned.getId()), request.capture(), eq("corr-1"), anyString(), eq(true));
        // CANCELLED, et non une suppression : ce chemin publie event.cancelled
        // puis event.participants.cancelled, donc les participants sont prévenus.
        assertEquals(EventStatus.CANCELLED, request.getValue().getStatus());
    }

    @Test
    void aFailingUnregisterDoesNotStopTheErasure() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        when(registrations.findUpcomingOf(eq(USER), any(), any()))
                .thenReturn(List.of(registration(first), registration(second)));
        when(eventService.unregister(eq(first), anyString())).thenThrow(new IllegalStateException("verrouillée"));

        service.erase(USER, null, later(2));

        // La seconde participation doit tout de même partir.
        verify(eventService).unregister(second, USER);
    }

    @Test
    void invitationsAndIdempotencyKeysAreRemoved() {
        service.erase(USER, null, later(2));

        verify(invitations).deleteByUserIdOrInvitedBy(USER);
        verify(idempotency).deleteByOwnerUserId(USER);
    }

    @Test
    void replayingTheErasementCancelsNothingMore() {
        when(events.findUpcomingByOwner(eq(USER), any())).thenReturn(List.of(event()));
        service.erase(USER, null, later(2));

        assertEquals(0, service.erase(USER, null, later(2)));

        verify(eventService, times(1)).updateStatus(any(), any(), any(), anyString(),
                org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    void pastOutingsAreNeverTouched() {
        // findUpcomingByOwner ne rend que les sorties à venir : les passées
        // restent lisibles, et leur organisateur est anonymisé par user-service.
        when(events.findUpcomingByOwner(eq(USER), any())).thenReturn(List.of());

        assertEquals(0, service.erase(USER, null, later(2)));

        verify(eventService, never()).updateStatus(any(), any(), any(), anyString(),
                org.mockito.ArgumentMatchers.anyBoolean());
    }

    // ---- outillage --------------------------------------------------------

    private EventRegistration registration(UUID eventId) {
        Event event = new Event();
        event.setId(eventId);
        EventRegistration registration = new EventRegistration();
        registration.setEvent(event);
        registration.setUserId(USER);
        registration.setStatus(RegistrationStatus.CONFIRMED);
        return registration;
    }

    private Event event() {
        Event event = new Event();
        event.setId(UUID.randomUUID());
        event.setOwnerUserId(USER);
        event.setStartAt(Instant.now().plusSeconds(86_400));
        event.setStatus(EventStatus.PUBLISHED);
        return event;
    }
}
