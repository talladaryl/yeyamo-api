package com.yeyamo_mobile.api.feed_service.infrastructure.messaging;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.feed_service.application.FeedProjectionCommandService;

/**
 * Les trois evenements de suppression de compte, cote feed-service.
 *
 * <p>Masquage <strong>par auteur</strong>, dans les deux audiences : « Pour
 * toi » et « Abonnements ». A l'effacement, les signaux d'affinite et les avis
 * du spectateur sont supprimes ; ses publications, elles, disparaissent par
 * {@code content.post.deleted}, que ce service consomme deja.</p>
 *
 * <p><strong>Rejouable</strong> : la table des evenements traites ecarte un
 * doublon, et les trois transitions sont de toute facon idempotentes.</p>
 */
@Component
public class AccountDeletionEventConsumer {
    private static final Logger log = LoggerFactory.getLogger(AccountDeletionEventConsumer.class);

    private static final String DELETION_REQUESTED = "user.deletion_requested";
    private static final String DELETION_CANCELLED = "user.deletion_cancelled";
    private static final String DELETED = "user.deleted";
    private static final Set<String> HANDLED = Set.of(DELETION_REQUESTED, DELETION_CANCELLED, DELETED);

    private final ObjectMapper mapper;
    private final FeedProjectionCommandService commands;
    private final ProcessedEventRepository processed;

    public AccountDeletionEventConsumer(ObjectMapper mapper, FeedProjectionCommandService commands,
            ProcessedEventRepository processed) {
        this.mapper = mapper;
        this.commands = commands;
        this.processed = processed;
    }

    @KafkaListener(
            id = "feed-account-deletion",
            topics = "${yeyamo.kafka.topics.user-events:user-events}",
            groupId = "${spring.kafka.consumer.group-id:feed-service}-account-deletion")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        String eventType = text(event, "eventType");
        if (eventType == null || !HANDLED.contains(eventType)) return;

        UUID eventId = UUID.fromString(required(event, "eventId"));
        if (processed.existsById(eventId)) return;

        JsonNode payload = event.path("payload");
        String authUserId = text(payload, "authUserId");
        if (authUserId == null || authUserId.isBlank()) {
            log.warn("event=FEED_ACCOUNT_DELETION_IGNORED eventType={} reason=NO_AUTH_USER_ID", eventType);
            receipt(eventId, eventType);
            return;
        }

        Instant occurredAt = instant(payload, "occurredAt");
        if (occurredAt == null) occurredAt = instant(event, "occurredAt");

        switch (eventType) {
            case DELETION_REQUESTED -> log.info("event=FEED_AUTHOR_MASKED authorId={} applied={}",
                    authUserId, commands.maskAuthor(authUserId, occurredAt));
            case DELETION_CANCELLED -> log.info("event=FEED_AUTHOR_UNMASKED authorId={} applied={}",
                    authUserId, commands.unmaskAuthor(authUserId, occurredAt));
            case DELETED -> {
                commands.eraseAuthor(authUserId, occurredAt);
                log.info("event=FEED_AUTHOR_ERASED authorId={}", authUserId);
            }
            default -> throw new IllegalStateException("Unreachable event type: " + eventType);
        }

        receipt(eventId, eventType);
    }

    private void receipt(UUID eventId, String eventType) {
        ProcessedEventEntity row = new ProcessedEventEntity();
        row.setEventId(eventId);
        row.setEventType(eventType);
        row.setProcessedAt(Instant.now());
        processed.save(row);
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
            log.warn("event=FEED_ACCOUNT_DELETION_BAD_DATE field={}", field);
            return null;
        }
    }

    private String required(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
        return value;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
