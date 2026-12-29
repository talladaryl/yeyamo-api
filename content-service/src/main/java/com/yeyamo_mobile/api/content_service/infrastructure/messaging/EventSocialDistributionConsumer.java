package com.yeyamo_mobile.api.content_service.infrastructure.messaging;

import java.time.Instant;
import java.util.UUID;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.content_service.application.EventPublishedSocialCommand;
import com.yeyamo_mobile.api.content_service.application.EventSocialDistributionService;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.ContentProcessedEventReceiptRepository;

/** Consumes only the explicit publication command emitted by event-service. */
@Component
public class EventSocialDistributionConsumer {
    private static final String EVENT_PUBLISHED = "event.published";

    private final ObjectMapper mapper;
    private final EventSocialDistributionService distribution;
    private final ContentProcessedEventReceiptRepository receipts;

    public EventSocialDistributionConsumer(
            ObjectMapper mapper,
            EventSocialDistributionService distribution,
            ContentProcessedEventReceiptRepository receipts) {
        this.mapper = mapper;
        this.distribution = distribution;
        this.receipts = receipts;
    }

    @KafkaListener(
            topics = "${yeyamo.kafka.topics.event-events:event.events}",
            groupId = "${spring.kafka.consumer.group-id:content-service}-event-social")
    public void consume(String raw) throws Exception {
        JsonNode event = validEnvelope(raw);
        String eventType = required(event, "eventType");
        if (!EVENT_PUBLISHED.equals(eventType)) {
            return;
        }

        UUID sourceEventId = UUID.fromString(required(event, "eventId"));
        if (receipts.existsById(sourceEventId)) {
            return;
        }

        JsonNode payload = event.path("payload");
        if (!"PUBLISHED".equals(required(payload, "status"))) {
            throw new IllegalArgumentException("event.published payload status must be PUBLISHED");
        }
        EventPublishedSocialCommand command = new EventPublishedSocialCommand(
                sourceEventId,
                UUID.fromString(required(payload, "eventId")),
                required(payload, "organizerUserId"),
                required(payload, "title"),
                text(payload, "description"),
                instant(payload, "startAt"),
                instant(payload, "endAt"),
                "PUBLIC".equals(required(payload, "visibility")),
                uuid(payload, "coverMediaId"),
                payload.path("publishToFeed").asBoolean(false),
                payload.path("publishToStory").asBoolean(false),
                text(payload, "countryCode"),
                text(payload, "languageCode"),
                text(event, "correlationId") == null ? sourceEventId.toString() : text(event, "correlationId"),
                // T2-C 2.4 : `activityKind` est pose par event-service depuis T2-C.
                // Absent d'un message anterieur : la publication garde alors le
                // libelle d'avant, et aucun champ existant ne change.
                text(payload, "activityKind"),
                // F1.6 : toute la galerie. Absente d'un message anterieur, ce qui
                // rend une liste vide et ramene au comportement d'avant.
                uuidList(payload, "mediaIds"));
        distribution.distribute(command);
    }

    private JsonNode validEnvelope(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        if (event.path("eventVersion").asInt(0) != 1) {
            throw new IllegalArgumentException("Unsupported event version");
        }
        if (!"event-service".equals(required(event, "producer"))) {
            throw new IllegalArgumentException("Unexpected producer");
        }
        required(event, "eventId");
        required(event, "eventType");
        required(event, "occurredAt");
        return event;
    }

    private String required(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    /**
     * Une liste d'identifiants, tolerante (F1.6).
     *
     * <p>Un champ absent, nul ou qui n'est pas un tableau rend une liste VIDE :
     * un message d'avant F1.6 ne doit pas faire echouer la projection. Un element
     * qui n'est pas un identifiant valable est ignore plutot que fatal -- une
     * galerie amoindrie vaut mieux qu'une publication perdue.</p>
     */
    private java.util.List<UUID> uuidList(JsonNode node, String field) {
        JsonNode array = node.path(field);
        if (!array.isArray()) {
            return java.util.List.of();
        }
        java.util.List<UUID> ids = new java.util.ArrayList<>();
        for (JsonNode element : array) {
            String raw = element.asText(null);
            if (raw == null || raw.isBlank()) {
                continue;
            }
            try {
                ids.add(UUID.fromString(raw));
            } catch (IllegalArgumentException ignored) {
                // Un identifiant abime ne fait pas tomber la publication entiere.
            }
        }
        return java.util.List.copyOf(ids);
    }

    private UUID uuid(JsonNode node, String field) {
        String value = text(node, field);
        return value == null || value.isBlank() ? null : UUID.fromString(value);
    }

    private Instant instant(JsonNode node, String field) {
        String value = required(node, field);
        return Instant.parse(value);
    }
}
