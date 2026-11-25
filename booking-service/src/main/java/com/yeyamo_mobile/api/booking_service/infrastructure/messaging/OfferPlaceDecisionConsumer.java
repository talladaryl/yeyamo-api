package com.yeyamo_mobile.api.booking_service.infrastructure.messaging;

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
import com.yeyamo_mobile.api.booking_service.application.OfferService;
import com.yeyamo_mobile.api.booking_service.domain.ProposedPlaceStatus;

/**
 * Apprend de place-service ce qu'il est advenu d'un lieu proposé depuis une offre.
 *
 * <p>Trois issues, et une seule retire quelque chose au partenaire :</p>
 * <ul>
 *   <li>{@code place.proposal_matched} : le lieu existait déjà, l'offre s'y rattache ;</li>
 *   <li>{@code place.proposal_validated} : le lieu est entré au catalogue, l'offre s'y
 *       rattache ;</li>
 *   <li>{@code place.proposal_rejected} : l'offre <strong>garde son adresse</strong> et
 *       reste visible. Seul le lieu n'entre pas au catalogue.</li>
 * </ul>
 *
 * <p>Seuls les sujets de type {@code OFFER} sont lus : les événements du même message
 * sont traités par event-service, qui lit {@code eventIds}. Groupe de consommateurs
 * dédié, et idempotence par l'application elle-même — poser deux fois le même lieu et
 * le même statut ne change rien.</p>
 */
@Component
public class OfferPlaceDecisionConsumer {
    private static final Logger log = LoggerFactory.getLogger(OfferPlaceDecisionConsumer.class);

    private final ObjectMapper mapper;
    private final OfferService offers;

    public OfferPlaceDecisionConsumer(ObjectMapper mapper, OfferService offers) {
        this.mapper = mapper;
        this.offers = offers;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.place-events:place.events}",
            groupId = "${spring.kafka.consumer.group-id:booking-service}-offer-place-decisions")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode envelope = mapper.readTree(raw);
        ProposedPlaceStatus decision = switch (String.valueOf(text(envelope, "eventType"))) {
            case "place.proposal_matched" -> ProposedPlaceStatus.MATCHED;
            case "place.proposal_validated" -> ProposedPlaceStatus.VALIDATED;
            case "place.proposal_rejected" -> ProposedPlaceStatus.REJECTED;
            default -> null;
        };
        if (decision == null) {
            return;
        }
        JsonNode payload = envelope.path("payload");
        String rawPlaceId = text(payload, "placeId");
        UUID placeId = rawPlaceId == null || rawPlaceId.isBlank() ? null : UUID.fromString(rawPlaceId);
        for (UUID offerId : offerIds(payload)) {
            offers.applyPlaceDecision(offerId, decision == ProposedPlaceStatus.REJECTED ? null : placeId, decision);
            log.info("event=OFFER_PLACE_DECISION_APPLIED offerId={} placeId={} status={}",
                    offerId, placeId, decision);
        }
    }

    /**
     * Les offres concernées.
     *
     * <p>{@code subjects} est la forme générale ({@code [{type, id}]}) ;
     * {@code offerId} est accepté aussi, pour un message qui ne porterait qu'une offre.
     * Un identifiant illisible est ignoré sans faire échouer les autres : un message
     * qui échoue repartirait en boucle.</p>
     */
    private List<UUID> offerIds(JsonNode payload) {
        List<UUID> ids = new ArrayList<>();
        JsonNode subjects = payload.path("subjects");
        if (subjects.isArray()) {
            for (JsonNode subject : subjects) {
                if ("OFFER".equals(text(subject, "type"))) {
                    add(ids, text(subject, "id"));
                }
            }
        }
        add(ids, text(payload, "offerId"));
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
