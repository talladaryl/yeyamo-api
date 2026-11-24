package com.yeyamo_mobile.api.event_service.event;

import java.time.Instant;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.event_service.service.AccountLifecycleService;

/**
 * Les trois événements de suppression de compte, côté sorties.
 *
 * <p><strong>Rejouable sans table de reçus.</strong> Les trois transitions sont
 * intrinsèquement idempotentes : la ligne de cycle de vie est réécrite en
 * place, la garde d'ordre écarte un événement périmé, et l'effacement est
 * absorbant — un second {@code user.deleted} n'annule donc rien de plus et ne
 * réémet aucun {@code event.cancelled}.</p>
 */
@Component
public class AccountDeletionEventConsumer {
    private static final Logger log = LoggerFactory.getLogger(AccountDeletionEventConsumer.class);

    private static final String DELETION_REQUESTED = "user.deletion_requested";
    private static final String DELETION_CANCELLED = "user.deletion_cancelled";
    private static final String DELETED = "user.deleted";
    private static final Set<String> HANDLED = Set.of(DELETION_REQUESTED, DELETION_CANCELLED, DELETED);

    private final ObjectMapper mapper;
    private final AccountLifecycleService lifecycle;

    public AccountDeletionEventConsumer(ObjectMapper mapper, AccountLifecycleService lifecycle) {
        this.mapper = mapper;
        this.lifecycle = lifecycle;
    }

    @KafkaListener(
            id = "event-account-deletion",
            topics = "${yeyamo.kafka.topics.user-events:user-events}",
            groupId = "${spring.kafka.consumer.group-id:event-service}-account-deletion")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        String eventType = text(event, "eventType");
        if (eventType == null || !HANDLED.contains(eventType)) return;

        JsonNode payload = event.path("payload");
        String authUserId = text(payload, "authUserId");
        if (authUserId == null || authUserId.isBlank()) {
            log.warn("event=EVENT_ACCOUNT_DELETION_IGNORED eventType={} reason=NO_AUTH_USER_ID", eventType);
            return;
        }

        Instant occurredAt = instant(payload, "occurredAt");
        if (occurredAt == null) occurredAt = instant(event, "occurredAt");
        String correlationId = text(event, "correlationId");

        switch (eventType) {
            case DELETION_REQUESTED -> log.info("event=EVENT_OWNER_MASKED userId={} applied={}",
                    authUserId, lifecycle.mask(authUserId, occurredAt));
            case DELETION_CANCELLED -> log.info("event=EVENT_OWNER_UNMASKED userId={} applied={}",
                    authUserId, lifecycle.unmask(authUserId, occurredAt));
            case DELETED -> log.info("event=EVENT_OWNER_ERASED userId={} cancelled={}",
                    authUserId, lifecycle.erase(authUserId, correlationId, occurredAt));
            default -> throw new IllegalStateException("Unreachable event type: " + eventType);
        }
    }

    /**
     * Une date ISO-8601, ou un nombre de secondes.
     *
     * <p>Les deux formes sont acceptées : le mapper auto-configuré de Spring
     * écrit une chaîne ISO-8601, mais un producteur mal configuré écrirait un
     * nombre, et la garde d'ordre ne doit pas se désactiver en silence.</p>
     */
    private Instant instant(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull()) return null;
        try {
            if (value.isNumber()) return Instant.ofEpochMilli(Math.round(value.asDouble() * 1000));
            return Instant.parse(value.asText());
        } catch (RuntimeException exception) {
            log.warn("event=EVENT_ACCOUNT_DELETION_BAD_DATE field={}", field);
            return null;
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
