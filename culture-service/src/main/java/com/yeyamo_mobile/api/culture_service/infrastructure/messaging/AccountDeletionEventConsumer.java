package com.yeyamo_mobile.api.culture_service.infrastructure.messaging;

import java.time.Instant;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.culture_service.application.AccountLifecycleService;

/**
 * Les trois evenements de suppression de compte, cote culture.
 *
 * <p><strong>Rejouable</strong> : la ligne de cycle de vie est reecrite en
 * place, le retrait d'une soumission deja WITHDRAWN est ignore, les
 * suppressions sont des {@code delete ... where}, et la garde d'ordre ecarte un
 * evenement perime.</p>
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
            id = "culture-account-deletion",
            topics = "${yeyamo.kafka.topics.user-events:user-events}",
            groupId = "${spring.kafka.consumer.group-id:culture-service}-account-deletion")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        String eventType = text(event, "eventType");
        if (eventType == null || !HANDLED.contains(eventType)) return;

        JsonNode payload = event.path("payload");
        String userId = text(payload, "authUserId");
        if (userId == null || userId.isBlank()) {
            log.warn("event=CULTURE_ACCOUNT_DELETION_IGNORED eventType={} reason=NO_AUTH_USER_ID", eventType);
            return;
        }

        Instant occurredAt = instant(payload, "occurredAt");
        if (occurredAt == null) occurredAt = instant(event, "occurredAt");

        switch (eventType) {
            case DELETION_REQUESTED -> log.info("event=CULTURE_AUTHOR_MASKED userId={} applied={}",
                    userId, lifecycle.mask(userId, occurredAt));
            case DELETION_CANCELLED -> log.info("event=CULTURE_AUTHOR_UNMASKED userId={} applied={}",
                    userId, lifecycle.unmask(userId, occurredAt));
            case DELETED -> log.info("event=CULTURE_AUTHOR_ERASED userId={} withdrawn={}",
                    userId, lifecycle.erase(userId, occurredAt));
            default -> throw new IllegalStateException("Unreachable event type: " + eventType);
        }
    }

    /** Une date ISO-8601, ou un nombre de secondes. */
    private Instant instant(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull()) return null;
        try {
            if (value.isNumber()) return Instant.ofEpochMilli(Math.round(value.asDouble() * 1000));
            return Instant.parse(value.asText());
        } catch (RuntimeException exception) {
            log.warn("event=CULTURE_ACCOUNT_DELETION_BAD_DATE field={}", field);
            return null;
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
