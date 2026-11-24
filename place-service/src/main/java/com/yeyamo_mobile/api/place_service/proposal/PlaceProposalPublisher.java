package com.yeyamo_mobile.api.place_service.proposal;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.outbox.PlaceOutboxMessage;
import com.yeyamo_mobile.api.place_service.outbox.PlaceOutboxRepository;

/**
 * Les événements que place-service publie autour d'une proposition de lieu, par son
 * outbox : écrits dans la même transaction que le lieu, donc jamais perdus ni publiés
 * pour un lieu qui n'existe pas.
 */
@Component
public class PlaceProposalPublisher {
    private final PlaceOutboxRepository outbox;
    private final ObjectMapper mapper;

    public PlaceProposalPublisher(PlaceOutboxRepository outbox, ObjectMapper mapper) {
        this.outbox = outbox;
        this.mapper = mapper;
    }

    /** L'événement a été rattaché à un lieu déjà publié : rien n'a été créé. */
    public void matched(String eventId, UUID placeId) {
        append("place.proposal_matched", placeId.toString(),
                Map.of("eventId", eventId, "placeId", placeId.toString()));
    }

    /** Le lieu proposé attend une décision : qu'il entre dans la file de validation. */
    public void validationRequested(Place place, List<String> eventIds) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("placeId", place.getId().toString());
        payload.put("name", place.getName());
        payload.put("address", place.getAddress());
        payload.put("countryCode", place.getCountryCode());
        payload.put("latitude", place.getLatitude());
        payload.put("longitude", place.getLongitude());
        payload.put("proposedByPartnerId",
                place.getProposedByPartnerId() == null ? null : place.getProposedByPartnerId().toString());
        payload.put("eventIds", eventIds);
        append("place.validation_requested", place.getId().toString(), payload);
    }

    /** Le lieu est validé : les événements qui l'ont proposé peuvent s'y rattacher. */
    public void validated(UUID placeId, List<String> eventIds) {
        append("place.proposal_validated", placeId.toString(),
                Map.of("placeId", placeId.toString(), "eventIds", eventIds));
    }

    /**
     * Le lieu est refusé. Les événements <strong>gardent</strong> leur adresse et
     * restent visibles : c'est le lieu qui n'entre pas au catalogue, pas l'événement
     * qui disparaît.
     */
    public void rejected(UUID placeId, List<String> eventIds) {
        append("place.proposal_rejected", placeId.toString(),
                Map.of("placeId", placeId.toString(), "eventIds", eventIds));
    }

    /**
     * La proposition n'a pas pu etre rattachee a une ville : l'evenement est relache.
     *
     * <p>Il garde son adresse et reste visible, comme pour un refus : c'est le lieu
     * qui n'entre pas au catalogue. Sans cet evenement, l'evenement du partenaire
     * resterait indefiniment en &laquo; verification du lieu &raquo;.</p>
     */
    public void unplaceable(String eventId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("placeId", null);
        payload.put("eventId", eventId);
        payload.put("reason", "NO_CITY_FOR_COUNTRY");
        append("place.proposal_rejected", eventId, payload);
    }

    private void append(String type, String aggregateId, Map<String, Object> payload) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", UUID.randomUUID().toString());
        envelope.put("eventType", type);
        envelope.put("eventVersion", 1);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("producer", "place-service");
        envelope.put("payload", payload);

        PlaceOutboxMessage message = new PlaceOutboxMessage();
        message.setId(UUID.randomUUID());
        message.setAggregateId(aggregateId);
        message.setEventType(type);
        message.setPayload(serialize(envelope));
        message.setOccurredAt(Instant.now());
        outbox.save(message);
    }

    private String serialize(Map<String, Object> envelope) {
        try {
            return mapper.writeValueAsString(envelope);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Payload non serialisable", failure);
        }
    }
}
