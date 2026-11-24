package com.yeyamo_mobile.api.event_service.partner;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.event_service.enums.ProposedPlaceStatus;
import com.yeyamo_mobile.api.event_service.service.EventService;

/**
 * Apprend de place-service ce qu'il est advenu d'un lieu proposé.
 *
 * <p>Trois issues, et une seule d'entre elles retire quelque chose au partenaire :</p>
 * <ul>
 *   <li>{@code place.proposal_matched} : le lieu existait déjà, l'événement s'y
 *       rattache ;</li>
 *   <li>{@code place.proposal_validated} : le lieu est entré au catalogue, l'événement
 *       s'y rattache ;</li>
 *   <li>{@code place.proposal_rejected} : l'événement <strong>garde son adresse</strong>
 *       et reste visible. Seul le lieu n'entre pas au catalogue.</li>
 * </ul>
 *
 * <p>Groupe de consommateurs dédié. L'idempotence vient de l'application elle-même :
 * poser le même {@code placeId} et le même statut une seconde fois ne change rien.</p>
 */
@Component
public class PlaceProposalDecisionConsumer {
    private static final Logger log = LoggerFactory.getLogger(PlaceProposalDecisionConsumer.class);

    private final ObjectMapper mapper;
    private final EventService events;

    public PlaceProposalDecisionConsumer(ObjectMapper mapper, EventService events) {
        this.mapper = mapper;
        this.events = events;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.place-events:place.events}",
            groupId = "${spring.kafka.consumer.group-id:event-service}-place-proposals")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode envelope = mapper.readTree(raw);
        ProposedPlaceStatus status = switch (String.valueOf(text(envelope, "eventType"))) {
            case "place.proposal_matched" -> ProposedPlaceStatus.MATCHED;
            case "place.proposal_validated" -> ProposedPlaceStatus.VALIDATED;
            case "place.proposal_rejected" -> ProposedPlaceStatus.REJECTED;
            default -> null;
        };
        if (status == null) {
            return;
        }
        JsonNode payload = envelope.path("payload");
        String rawPlaceId = text(payload, "placeId");
        UUID placeId = rawPlaceId == null ? null : UUID.fromString(rawPlaceId);
        for (UUID eventId : eventIds(payload)) {
            events.applyPlaceDecision(eventId, status == ProposedPlaceStatus.REJECTED ? null : placeId, status);
            log.info("event=EVENT_PLACE_DECISION_APPLIED eventId={} placeId={} status={}",
                    eventId, placeId, status);
        }
    }

    /** {@code eventIds} pour une décision groupée, {@code eventId} pour un rattachement. */
    private List<UUID> eventIds(JsonNode payload) {
        List<UUID> ids = new ArrayList<>();
        JsonNode array = payload.path("eventIds");
        if (array.isArray()) {
            array.forEach(value -> add(ids, value.asText(null)));
        }
        add(ids, text(payload, "eventId"));
        return ids;
    }

    private void add(List<UUID> ids, String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        try {
            UUID id = UUID.fromString(raw);
            if (!ids.contains(id)) {
                ids.add(id);
            }
        } catch (IllegalArgumentException ignored) {
            // Un identifiant illisible ne doit pas faire echouer la decision des autres.
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
