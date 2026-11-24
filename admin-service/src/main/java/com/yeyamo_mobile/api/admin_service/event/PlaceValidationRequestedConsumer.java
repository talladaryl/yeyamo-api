package com.yeyamo_mobile.api.admin_service.event;

import java.util.UUID;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.admin_service.service.ValidationService;

/**
 * Fait entrer dans la file de validation un lieu propose par un partenaire depuis son
 * evenement.
 *
 * <p>Meme mecanisme que {@link PartnerSubmittedConsumer} pour un dossier partenaire :
 * un evenement sur le sujet du service producteur, consomme ici, idempotent par
 * {@code eventId}. C'etait le seul maillon manquant — un lieu ne pouvait entrer dans
 * la file que par un appel REST d'administrateur.</p>
 */
@Component
public class PlaceValidationRequestedConsumer {
    private final ObjectMapper mapper;
    private final ValidationService service;
    private final AdminProcessedEventRepository processed;

    public PlaceValidationRequestedConsumer(ObjectMapper mapper, ValidationService service,
            AdminProcessedEventRepository processed) {
        this.mapper = mapper;
        this.service = service;
        this.processed = processed;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.place-events:place.events}",
            groupId = "${spring.kafka.consumer.group-id:admin-service}-place-proposals")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        if (!"place.validation_requested".equals(text(event, "eventType"))) {
            return;
        }
        UUID eventId = UUID.fromString(required(event, "eventId"));
        if (processed.existsById(eventId)) {
            return;
        }
        JsonNode payload = event.path("payload");
        UUID placeId = UUID.fromString(required(payload, "placeId"));
        String partner = text(payload, "proposedByPartnerId");
        service.createPlaceValidationFromEvent(placeId, partner == null ? null : UUID.fromString(partner),
                text(payload, "name"));
        processed.save(new AdminProcessedEvent(eventId, "place.validation_requested"));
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
}
