package com.yeyamo_mobile.api.place_service.proposal;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * Applique la décision de l'administrateur sur un lieu proposé.
 *
 * <p>Avant ce consommateur, valider un lieu dans la console ne changeait
 * <strong>rien</strong> dans place-service : le lieu restait invisible et les
 * événements qui l'avaient proposé ne s'y rattachaient jamais.</p>
 *
 * <p>Un lieu refusé passe en {@code ARCHIVED} : il disparaît du catalogue, mais les
 * événements qui l'ont proposé gardent leur adresse et restent visibles.</p>
 */
@Component
public class PlaceValidationDecisionConsumer {
    private static final Logger log = LoggerFactory.getLogger(PlaceValidationDecisionConsumer.class);

    private final ObjectMapper mapper;
    private final PlaceRepository places;
    private final PlaceEventProposalRepository proposals;
    private final PlaceProposalPublisher publisher;

    public PlaceValidationDecisionConsumer(ObjectMapper mapper, PlaceRepository places,
            PlaceEventProposalRepository proposals, PlaceProposalPublisher publisher) {
        this.mapper = mapper;
        this.places = places;
        this.proposals = proposals;
        this.publisher = publisher;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.admin-events:admin.events}",
            groupId = "${spring.kafka.consumer.group-id:place-service}-place-decisions")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode envelope = mapper.readTree(raw);
        String type = text(envelope, "eventType");
        boolean approved = "place.validation_approved".equals(type);
        boolean rejected = "place.validation_rejected".equals(type);
        if (!approved && !rejected) {
            return;
        }
        String rawPlaceId = text(envelope.path("payload"), "placeId");
        if (rawPlaceId == null) {
            return;
        }
        UUID placeId = UUID.fromString(rawPlaceId);
        Place place = places.findById(placeId).orElse(null);
        if (place == null) {
            return;
        }
        PlaceStatus target = approved ? PlaceStatus.PUBLISHED : PlaceStatus.ARCHIVED;
        if (place.getStatus() == target) {
            // Rejeu : rien a changer, et surtout rien a republier.
            return;
        }
        place.setStatus(target);
        places.save(place);

        // Tous les sujets du lieu : evenements et offres. La charge utile porte les
        // deux formes, pour qu'event-service lise `eventIds` comme avant et que
        // booking-service lise `subjects`.
        List<PlaceEventProposal> subjects = proposals.findByPlaceId(placeId);
        if (approved) {
            publisher.validated(placeId, PlaceProposalPublisher.Subject.of(subjects));
        } else {
            publisher.rejected(placeId, PlaceProposalPublisher.Subject.of(subjects));
        }
        log.info("event=PLACE_PROPOSAL_DECIDED placeId={} status={} subjects={}",
                placeId, target, subjects.size());
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
