package com.yeyamo_mobile.api.auth_service.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.models.User;

/**
 * La clé de partition des trois événements du cycle de suppression.
 *
 * <p>Les trois doivent partager la même clé Kafka — l'identifiant du compte —
 * pour atterrir dans la même partition et donc arriver dans l'ordre où ils ont
 * été émis. Sans cela, un {@code user.deletion_cancelled} pourrait précéder le
 * {@code user.deletion_requested} qu'il annule, et le compte resterait masqué
 * pour toujours.</p>
 *
 * <p>Ce test verrouille les deux maillons : la ligne d'outbox porte bien
 * l'identifiant comme {@code aggregateId}, et le publicateur passe bien cet
 * {@code aggregateId} comme clé de message.</p>
 */
class AccountLifecycleEventOrderingTests {

    private static final Long USER_ID = 42L;

    // Le meme reglage que le mapper auto-configure de Spring, qui est celui
    // que AuthEventOutbox recoit : Jackson brut ecrirait un Instant sous forme
    // de nombre de secondes, et les consommateurs attendent une date ISO-8601.
    private final ObjectMapper mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final List<AuthOutboxEvent> rows = new ArrayList<>();
    private AuthOutboxRepository repository;
    private AuthEventOutbox outbox;
    private User user;

    @BeforeEach
    void setup() {
        rows.clear();
        repository = mock(AuthOutboxRepository.class);
        when(repository.save(any(AuthOutboxEvent.class))).thenAnswer(call -> {
            AuthOutboxEvent row = call.getArgument(0);
            rows.add(row);
            return row;
        });
        outbox = new AuthEventOutbox(repository, mapper, authUserId -> null);

        user = new User();
        user.setId(USER_ID);
        user.setEmail("awa@example.com");
        user.setStatus(UserStatus.PENDING_DELETION);
    }

    @Test
    void theThreeLifecycleEventsShareTheAccountIdentifierAsKey() {
        outbox.accountDeletionRequested(user, Instant.now().plusSeconds(300), "corr-1");
        outbox.accountDeletionCancelled(user, "corr-2");
        outbox.accountDeleted(user, "corr-3");

        assertEquals(3, rows.size());
        for (AuthOutboxEvent row : rows) {
            // C'est ce champ que AuthOutboxPublisher passe comme clé de message.
            assertEquals(String.valueOf(USER_ID), row.getAggregateId(), row.getEventType());
        }
        assertEquals(List.of("user.deletion_requested", "user.deletion_cancelled", "user.deleted"),
                rows.stream().map(AuthOutboxEvent::getEventType).toList());
    }

    @Test
    void thePublisherUsesTheAggregateIdAsTheMessageKey() {
        outbox.accountDeletionRequested(user, Instant.now().plusSeconds(300), "corr-1");
        AuthOutboxEvent row = rows.getFirst();

        AuthOutboxRepository unpublished = mock(AuthOutboxRepository.class);
        when(unpublished.findTop100ByPublishedAtIsNullOrderByOccurredAtAsc()).thenReturn(List.of(row));
        @SuppressWarnings("unchecked")
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        @SuppressWarnings("unchecked")
        SendResult<String, String> result = mock(SendResult.class);
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(result));

        new AuthOutboxPublisher(unpublished, kafka, "user-events").publish();

        // La clé, et non la charge utile : deux événements du même compte
        // partagent donc la même partition.
        verify(kafka).send(eq("user-events"), eq(String.valueOf(USER_ID)), anyString());
    }

    @Test
    void theCreationEventKeepsTheSameKeySoNoOtherEventIsReordered() {
        // L'alignement ne devait rien changer pour les autres événements de
        // user-events : user.created portait déjà cette clé.
        outbox.userCreated(user, "Awa Diop", "corr-0");
        assertEquals(String.valueOf(USER_ID), rows.getFirst().getAggregateId());
    }

    @Test
    void eachLifecycleEventCarriesTheMomentItHappened() throws Exception {
        Instant scheduled = Instant.parse("2026-12-17T10:00:00Z");
        outbox.accountDeletionRequested(user, scheduled, "corr-1");

        JsonNode envelope = mapper.readTree(rows.getFirst().getPayload());
        JsonNode payload = envelope.path("payload");

        // occurredAt est ce que les consommateurs comparent pour écarter un
        // événement arrivé en retard.
        assertNotNull(payload.get("occurredAt"));
        assertEquals(String.valueOf(USER_ID), payload.path("authUserId").asText());
        assertEquals(scheduled.toString(), payload.path("scheduledDeletionAt").asText());
        assertTrue(envelope.path("occurredAt").isTextual());
    }
}
