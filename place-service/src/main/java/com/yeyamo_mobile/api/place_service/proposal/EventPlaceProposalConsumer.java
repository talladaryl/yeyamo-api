package com.yeyamo_mobile.api.place_service.proposal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Reçoit les lieux proposés par les partenaires depuis leurs <strong>événements</strong>.
 *
 * <p>Tout le travail — reconnaissance d'un lieu existant, réutilisation d'une
 * proposition en attente, création en {@code PENDING} — est fait par
 * {@link PlaceProposalIntake}, que partage le consommateur des offres. Ce
 * consommateur-ci ne fait que lire {@code event.place_proposed} et le traduire en
 * sujet {@code EVENT}.</p>
 *
 * <p>L'idempotence tient à la clé primaire de {@link PlaceEventProposal} : un événement
 * rejoué est reconnu et ignoré.</p>
 */
@Component
public class EventPlaceProposalConsumer {
    private static final Logger log = LoggerFactory.getLogger(EventPlaceProposalConsumer.class);

    private final ObjectMapper mapper;
    private final PlaceProposalIntake intake;

    public EventPlaceProposalConsumer(ObjectMapper mapper, PlaceProposalIntake intake) {
        this.mapper = mapper;
        this.intake = intake;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.event-events:event.events}",
            groupId = "${spring.kafka.consumer.group-id:place-service}-place-proposals")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode envelope = mapper.readTree(raw);
        if (!"event.place_proposed".equals(text(envelope, "eventType"))) {
            return;
        }
        JsonNode payload = envelope.path("payload");
        PlaceProposalIntake.Proposal proposal = PlaceProposalIntake.Proposal.from(payload,
                PlaceEventProposal.EVENT, "eventId", "PARTNER_EVENT");
        if (proposal == null) {
            log.warn("event=PLACE_PROPOSAL_INCOMPLETE eventId={}", text(payload, "eventId"));
            return;
        }
        intake.accept(proposal);
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
