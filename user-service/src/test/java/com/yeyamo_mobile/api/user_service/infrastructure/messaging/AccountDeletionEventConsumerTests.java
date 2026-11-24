package com.yeyamo_mobile.api.user_service.infrastructure.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.user_service.application.AccountLifecycleService;

/**
 * Les trois événements de suppression, côté user-service.
 *
 * <p>Ce qui est pincé ici : chaque type d'événement déclenche la bonne
 * transition et une seule, un rejeu ne fait rien, et les autres événements du
 * sujet {@code user-events} sont ignorés sans être marqués comme traités.</p>
 */
class AccountDeletionEventConsumerTests {

    /** La date que portent les charges utiles de ce fichier. */
    private static final Instant OCCURRED_AT = Instant.parse("2026-11-17T10:00:00Z");

    private AccountLifecycleService lifecycle;
    private ProcessedEventRepository processedEvents;
    private AccountDeletionEventConsumer consumer;
    private Set<UUID> processed;

    @BeforeEach
    void setup() {
        lifecycle = mock(AccountLifecycleService.class);
        processedEvents = mock(ProcessedEventRepository.class);
        processed = new HashSet<>();

        when(processedEvents.existsById(any(UUID.class)))
                .thenAnswer(call -> processed.contains(call.<UUID>getArgument(0)));
        when(processedEvents.save(any(ProcessedEventEntity.class))).thenAnswer(call -> {
            ProcessedEventEntity row = call.getArgument(0);
            processed.add(row.getEventId());
            return row;
        });

        consumer = new AccountDeletionEventConsumer(new ObjectMapper(), lifecycle, processedEvents);
    }

    @Test
    void aDeletionRequestMasksTheProfile() throws Exception {
        consumer.consume(event("user.deletion_requested", UUID.randomUUID(), "42"));

        verify(lifecycle).maskForDeletion(eq("42"), eq(OCCURRED_AT));
        verify(lifecycle, never()).erase(any(), any());
        verify(lifecycle, never()).cancelDeletion(any(), any());
    }

    @Test
    void aCancellationRestoresTheProfile() throws Exception {
        consumer.consume(event("user.deletion_cancelled", UUID.randomUUID(), "42"));

        verify(lifecycle).cancelDeletion(eq("42"), eq(OCCURRED_AT));
        verify(lifecycle, never()).erase(any(), any());
    }

    @Test
    void anErasureErasesTheProfile() throws Exception {
        consumer.consume(event("user.deleted", UUID.randomUUID(), "42"));

        verify(lifecycle).erase(eq("42"), eq(OCCURRED_AT));
        verify(lifecycle, never()).maskForDeletion(any(), any());
    }

    @Test
    void replayingTheSameEventChangesNothing() throws Exception {
        UUID eventId = UUID.randomUUID();
        String raw = event("user.deleted", eventId, "42");

        consumer.consume(raw);
        // Kafka peut redélivrer : la table processed_events écarte le second
        // passage, et la transition est de toute façon idempotente.
        consumer.consume(raw);
        consumer.consume(raw);

        verify(lifecycle, times(1)).erase(eq("42"), any());
        verify(processedEvents, times(1)).save(any(ProcessedEventEntity.class));
    }

    @Test
    void theThreeEventsCanArriveInSequenceForOneAccount() throws Exception {
        consumer.consume(event("user.deletion_requested", UUID.randomUUID(), "42"));
        consumer.consume(event("user.deletion_cancelled", UUID.randomUUID(), "42"));
        consumer.consume(event("user.deletion_requested", UUID.randomUUID(), "42"));
        consumer.consume(event("user.deleted", UUID.randomUUID(), "42"));

        verify(lifecycle, times(2)).maskForDeletion(eq("42"), any());
        verify(lifecycle, times(1)).cancelDeletion(eq("42"), any());
        verify(lifecycle, times(1)).erase(eq("42"), any());
        assertEquals(4, processed.size());
    }

    @Test
    void anotherEventOfTheSameTopicIsLeftAlone() throws Exception {
        // user-events porte aussi user.created et les événements
        // d'administration : ils sont ignorés sans être marqués comme traités,
        // pour que leur propre consommateur les voie encore.
        consumer.consume(event("user.created", UUID.randomUUID(), "42"));
        consumer.consume(event("user.password_changed", UUID.randomUUID(), "42"));

        verify(lifecycle, never()).maskForDeletion(any(), any());
        verify(lifecycle, never()).cancelDeletion(any(), any());
        verify(lifecycle, never()).erase(any(), any());
        verify(processedEvents, never()).save(any(ProcessedEventEntity.class));
    }

    @Test
    void aPayloadWithoutAnIdentifierIsAcknowledgedRatherThanRetriedForever() throws Exception {
        UUID eventId = UUID.randomUUID();

        consumer.consume("""
                {
                  "eventType": "user.deleted",
                  "eventId": "%s",
                  "payload": { "occurredAt": "2026-11-17T10:00:00Z" }
                }
                """.formatted(eventId));

        // Rien à faire, mais surtout : pas de boucle de redélivrance.
        verify(lifecycle, never()).erase(any(), any());
        verify(processedEvents).save(any(ProcessedEventEntity.class));
    }

    @Test
    void theProfileIdOfThePayloadIsNotRequired() throws Exception {
        // auth-service l'omet quand sa projection n'a pas encore reçu le
        // profil. authUserId suffit : c'est la clé des contenus.
        consumer.consume(event("user.deleted", UUID.randomUUID(), "42"));
        verify(lifecycle).erase(eq("42"), any());
    }

    @Test
    void theMomentOfTheEventIsForwardedSoTheGuardCanCompareIt() throws Exception {
        consumer.consume(event("user.deletion_requested", UUID.randomUUID(), "42"));

        // C'est cette date que le domaine compare au curseur : sans elle, la
        // garde d'ordre serait inopérante.
        verify(lifecycle).maskForDeletion("42", OCCURRED_AT);
    }

    @Test
    void anEventWithoutItsMomentIsStillApplied() throws Exception {
        UUID eventId = UUID.randomUUID();

        consumer.consume("""
                {
                  "eventType": "user.deletion_requested",
                  "eventId": "%s",
                  "payload": { "authUserId": "42" }
                }
                """.formatted(eventId));

        // Un producteur qui n'envoie pas occurredAt garde l'ancien
        // comportement : le plus récent gagne. Mieux que de ne rien appliquer.
        verify(lifecycle).maskForDeletion("42", null);
    }

    private String event(String eventType, UUID eventId, String authUserId) {
        return """
                {
                  "eventType": "%s",
                  "eventId": "%s",
                  "eventVersion": 1,
                  "producer": "auth-service",
                  "correlationId": "corr-1",
                  "payload": {
                    "authUserId": "%s",
                    "occurredAt": "2026-11-17T10:00:00Z"
                  }
                }
                """.formatted(eventType, eventId, authUserId);
    }
}
