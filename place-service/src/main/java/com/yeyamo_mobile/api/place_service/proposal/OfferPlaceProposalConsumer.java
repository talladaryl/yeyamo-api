package com.yeyamo_mobile.api.place_service.proposal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Reçoit les lieux proposés depuis une <strong>offre réservable</strong> : activité ou
 * table.
 *
 * <p>Même traitement que pour un événement ({@link PlaceProposalIntake}), et c'est
 * voulu : une offre et un événement signalés au même endroit, sous le même nom,
 * réutilisent <strong>le même lieu en attente</strong> plutôt que d'en créer deux à
 * valider.</p>
 *
 * <p>Sujet {@code booking.events}, groupe de consommateurs dédié
 * {@code …-offer-proposals}, pour ne pas voler les messages du consommateur des
 * événements.</p>
 */
@Component
public class OfferPlaceProposalConsumer {
    private static final Logger log = LoggerFactory.getLogger(OfferPlaceProposalConsumer.class);

    private final ObjectMapper mapper;
    private final PlaceProposalIntake intake;

    public OfferPlaceProposalConsumer(ObjectMapper mapper, PlaceProposalIntake intake) {
        this.mapper = mapper;
        this.intake = intake;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.booking-events:booking.events}",
            groupId = "${spring.kafka.consumer.group-id:place-service}-offer-proposals")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode envelope = mapper.readTree(raw);
        if (!"offer.place_proposed".equals(text(envelope, "eventType"))) {
            return;
        }
        JsonNode payload = envelope.path("payload");
        PlaceProposalIntake.Proposal proposal = PlaceProposalIntake.Proposal.from(payload,
                PlaceEventProposal.OFFER, "offerId", "PARTNER_OFFER");
        if (proposal == null) {
            log.warn("event=OFFER_PLACE_PROPOSAL_INCOMPLETE offerId={}", text(payload, "offerId"));
            return;
        }
        intake.accept(proposal);
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
