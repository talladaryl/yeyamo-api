package com.yeyamo_mobile.api.place_service.proposal;

import java.time.Instant;
import java.util.ArrayList;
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
 *
 * <p><strong>Compatibilité, depuis P5.</strong> Une proposition peut venir d'un
 * événement ou d'une offre réservable. Les décisions portent donc
 * {@code subjects: [{type, id}]}, <strong>en plus</strong> des champs
 * {@code eventId} et {@code eventIds} d'avant : event-service continue de fonctionner
 * sans aucune modification, et booking-service lit {@code subjects}.</p>
 */
@Component
public class PlaceProposalPublisher {
    private final PlaceOutboxRepository outbox;
    private final ObjectMapper mapper;

    public PlaceProposalPublisher(PlaceOutboxRepository outbox, ObjectMapper mapper) {
        this.outbox = outbox;
        this.mapper = mapper;
    }

    /** Le sujet a été rattaché à un lieu déjà publié : rien n'a été créé. */
    public void matched(String subjectType, String subjectId, UUID placeId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("placeId", placeId.toString());
        addSubjects(payload, List.of(new Subject(subjectType, subjectId)));
        append("place.proposal_matched", placeId.toString(), payload);
    }

    /** Forme historique : un événement. */
    public void matched(String eventId, UUID placeId) {
        matched(PlaceEventProposal.EVENT, eventId, placeId);
    }

    /** Le lieu proposé attend une décision : qu'il entre dans la file de validation. */
    public void validationRequested(Place place, List<Subject> subjects) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("placeId", place.getId().toString());
        payload.put("name", place.getName());
        payload.put("address", place.getAddress());
        payload.put("countryCode", place.getCountryCode());
        payload.put("latitude", place.getLatitude());
        payload.put("longitude", place.getLongitude());
        payload.put("proposedByPartnerId",
                place.getProposedByPartnerId() == null ? null : place.getProposedByPartnerId().toString());
        addSubjects(payload, subjects);
        append("place.validation_requested", place.getId().toString(), payload);
    }

    /** Le lieu est validé : les sujets qui l'ont proposé peuvent s'y rattacher. */
    public void validated(UUID placeId, List<Subject> subjects) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("placeId", placeId.toString());
        addSubjects(payload, subjects);
        append("place.proposal_validated", placeId.toString(), payload);
    }

    /**
     * Le lieu est refusé. Les sujets <strong>gardent</strong> leur adresse et restent
     * visibles : c'est le lieu qui n'entre pas au catalogue, pas l'événement ni l'offre
     * qui disparaît.
     */
    public void rejected(UUID placeId, List<Subject> subjects) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("placeId", placeId.toString());
        addSubjects(payload, subjects);
        append("place.proposal_rejected", placeId.toString(), payload);
    }

    /**
     * La proposition n'a pas pu être rattachée à une ville : le sujet est relâché.
     *
     * <p>Il garde son adresse et reste visible, comme pour un refus. Sans cet
     * événement, l'événement ou l'offre resterait indéfiniment en « vérification du
     * lieu ».</p>
     */
    public void unplaceable(String subjectType, String subjectId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("placeId", null);
        payload.put("reason", "NO_CITY_FOR_COUNTRY");
        addSubjects(payload, List.of(new Subject(subjectType, subjectId)));
        append("place.proposal_rejected", subjectId, payload);
    }

    /** Forme historique : un événement. */
    public void unplaceable(String eventId) {
        unplaceable(PlaceEventProposal.EVENT, eventId);
    }

    /**
     * Pose les trois formes dans la charge utile.
     *
     * <p>{@code subjects} est la forme générale ; {@code eventIds} et {@code eventId}
     * ne portent que les événements, pour qu'event-service — qui ne connaît qu'eux —
     * lise exactement ce qu'il lisait avant.</p>
     */
    private void addSubjects(Map<String, Object> payload, List<Subject> subjects) {
        List<Map<String, String>> described = new ArrayList<>();
        List<String> eventIds = new ArrayList<>();
        for (Subject subject : subjects) {
            described.add(Map.of("type", subject.type(), "id", subject.id()));
            if (PlaceEventProposal.EVENT.equals(subject.type())) {
                eventIds.add(subject.id());
            }
        }
        payload.put("subjects", described);
        payload.put("eventIds", eventIds);
        if (eventIds.size() == 1) {
            payload.put("eventId", eventIds.get(0));
        }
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

    /** Ce qui a proposé un lieu : un événement ou une offre. */
    public record Subject(String type, String id) {
        public static Subject of(PlaceEventProposal proposal) {
            return new Subject(proposal.getSubjectType(), proposal.getSubjectId());
        }

        public static List<Subject> of(List<PlaceEventProposal> proposals) {
            return proposals.stream().map(Subject::of).toList();
        }
    }
}
