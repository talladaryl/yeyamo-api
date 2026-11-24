package com.yeyamo_mobile.api.messaging_service.infrastructure.messaging;

import java.time.Instant;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.messaging_service.application.AccountLifecycleService;

/**
 * Les trois evenements de suppression de compte, cote messagerie.
 *
 * <p><strong>Rejouable sans table de recus.</strong> Ce service n'en a pas, et
 * les trois transitions sont intrinsequement idempotentes : la ligne de cycle de
 * vie est reecrite en place, les suppressions d'appartenance et de cles
 * d'idempotence sont des {@code delete ... where}, et la garde d'ordre ecarte un
 * evenement perime. Rejouer un message ne produit donc aucun effet
 * supplementaire.</p>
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
            id = "messaging-account-deletion",
            topics = "${yeyamo.kafka.topics.user-events:user-events}",
            groupId = "${spring.kafka.consumer.group-id:messaging-service}-account-deletion")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        String eventType = text(event, "eventType");
        if (eventType == null || !HANDLED.contains(eventType)) return;

        JsonNode payload = event.path("payload");
        String authUserId = text(payload, "authUserId");
        if (authUserId == null || authUserId.isBlank()) {
            log.warn("event=MESSAGING_ACCOUNT_DELETION_IGNORED eventType={} reason=NO_AUTH_USER_ID", eventType);
            return;
        }

        Instant occurredAt = instant(payload, "occurredAt");
        if (occurredAt == null) occurredAt = instant(event, "occurredAt");

        switch (eventType) {
            case DELETION_REQUESTED -> log.info("event=MESSAGING_AUTHOR_MASKED authUserId={} applied={}",
                    authUserId, lifecycle.mask(authUserId, occurredAt));
            case DELETION_CANCELLED -> log.info("event=MESSAGING_AUTHOR_UNMASKED authUserId={} applied={}",
                    authUserId, lifecycle.unmask(authUserId, occurredAt));
            case DELETED -> log.info("event=MESSAGING_AUTHOR_ERASED authUserId={} memberships={}",
                    authUserId, lifecycle.erase(authUserId, occurredAt));
            default -> throw new IllegalStateException("Unreachable event type: " + eventType);
        }
    }

    /**
     * Une date ISO-8601, ou un nombre de secondes.
     *
     * <p>Les deux formes sont acceptees : le mapper auto-configure de Spring
     * ecrit une chaine ISO-8601, mais un producteur mal configure ecrirait un
     * nombre, et la garde d'ordre ne doit pas se desactiver en silence.</p>
     */
    private Instant instant(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull()) return null;
        try {
            if (value.isNumber()) return Instant.ofEpochMilli(Math.round(value.asDouble() * 1000));
            return Instant.parse(value.asText());
        } catch (RuntimeException exception) {
            log.warn("event=MESSAGING_ACCOUNT_DELETION_BAD_DATE field={}", field);
            return null;
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
