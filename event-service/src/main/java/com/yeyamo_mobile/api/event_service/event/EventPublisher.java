package com.yeyamo_mobile.api.event_service.event;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.outbox.EventOutboxMessage;
import com.yeyamo_mobile.api.event_service.outbox.EventOutboxRepository;

@Component
public class EventPublisher {

    private final ObjectMapper objectMapper;
    private final EventOutboxRepository repository;

    public EventPublisher(
            ObjectMapper objectMapper,
            EventOutboxRepository repository
    ) {
        this.objectMapper = objectMapper;
        this.repository = repository;
    }

    public void publishCreated(Event event, String correlationId, String actorId) {
        publish("event.created", event, correlationId, actorId);
    }

    public void publishUpdated(Event event, String correlationId, String actorId) {
        publish("event.updated", event, correlationId, actorId);
    }

    /**
     * Explicit business transition consumed by content-service. This is never
     * emitted from Event creation while the Event remains pending.
     */
    public void publishPublished(Event event, String correlationId, String actorId) {
        publish("event.published", event, correlationId, actorId);
    }

    public void publishCancelled(Event event, String correlationId, String actorId) {
        publish("event.cancelled", event, correlationId, actorId);
    }

    public void publishCompleted(Event event, String correlationId, String actorId) {
        publish("event.completed", event, correlationId, actorId);
    }

    /**
     * Emits a notification-only event with explicit recipients.  The event
     * service selects participants from its own transactional read model; the
     * notification service never has to guess or fan out to every user.
     */
    public void publishTargeted(String eventType, Event event, Collection<String> recipients,
            String correlationId, String actorId, Map<String, Object> details) {
        List<String> recipientIds = recipients == null ? List.of() : recipients.stream()
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .toList();
        if (recipientIds.isEmpty()) return;
        Map<String, Object> payload = new LinkedHashMap<>();
        DomainEventPayload base = toPayload(event);
        payload.put("eventId", base.eventId());
        payload.put("placeId", base.placeId());
        payload.put("organizerUserId", base.organizerUserId());
        payload.put("title", base.title());
        payload.put("startAt", base.startAt());
        payload.put("endAt", base.endAt());
        payload.put("status", base.status());
        payload.put("visibility", base.visibility());
        payload.put("activityKind", base.activityKind());
        payload.put("recipientIds", recipientIds);
        if (recipientIds.size() == 1) payload.put("recipientId", recipientIds.getFirst());
        if (details != null) payload.putAll(details);

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", UUID.randomUUID());
        envelope.put("eventType", eventType);
        envelope.put("eventVersion", 1);
        envelope.put("occurredAt", Instant.now());
        envelope.put("producer", "event-service");
        envelope.put("aggregateType", "event");
        envelope.put("aggregateId", event.getId().toString());
        envelope.put("correlationId", correlationId);
        envelope.put("actorId", actorId);
        envelope.put("payload", payload);
        try {
            EventOutboxMessage message = new EventOutboxMessage();
            message.setId((UUID) envelope.get("eventId"));
            message.setAggregateId(event.getId().toString());
            message.setEventType(eventType);
            message.setPayload(objectMapper.writeValueAsString(envelope));
            message.setOccurredAt((Instant) envelope.get("occurredAt"));
            repository.save(message);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Impossible de serialiser l'evenement cible " + event.getId(), exception);
        }
    }

    /**
     * Annonce a place-service qu'un partenaire signale un lieu qui n'existe pas encore.
     *
     * <p>Passe par l'outbox : ecrit dans la meme transaction que l'evenement, donc
     * jamais publie pour un evenement qui n'a pas ete enregistre, et jamais perdu.</p>
     */
    public void publishPlaceProposed(Event event, com.yeyamo_mobile.api.event_service.dto.ProposedPlaceRequest proposal,
            String correlationId, String actorId) {
        java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("eventId", event.getId().toString());
        payload.put("partnerId", event.getPartnerId() == null ? null : event.getPartnerId().toString());
        payload.put("ownerUserId", event.getOwnerUserId());
        payload.put("name", proposal.name());
        payload.put("address", proposal.address());
        payload.put("city", proposal.city());
        payload.put("countryCode", event.getGeography() == null ? null : event.getGeography().getCountryCode());
        payload.put("latitude", proposal.latitude());
        payload.put("longitude", proposal.longitude());
        payload.put("categoryId", proposal.categoryId());
        payload.put("occurredAt", java.time.Instant.now().toString());

        java.util.Map<String, Object> envelope = new java.util.LinkedHashMap<>();
        java.util.UUID eventId = java.util.UUID.randomUUID();
        java.time.Instant now = java.time.Instant.now();
        envelope.put("eventId", eventId.toString());
        envelope.put("eventType", "event.place_proposed");
        envelope.put("eventVersion", 1);
        envelope.put("occurredAt", now.toString());
        envelope.put("producer", "event-service");
        envelope.put("correlationId", correlationId);
        envelope.put("actorId", actorId);
        envelope.put("payload", payload);
        try {
            EventOutboxMessage message = new EventOutboxMessage();
            message.setId(eventId);
            message.setAggregateId(event.getId().toString());
            message.setEventType("event.place_proposed");
            message.setPayload(objectMapper.writeValueAsString(envelope));
            message.setOccurredAt(now);
            repository.save(message);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Impossible de serialiser la proposition de lieu " + event.getId(),
                    exception);
        }
    }

    private void publish(String eventType, Event event, String correlationId, String actorId) {
        DomainEvent domainEvent = DomainEvent.of(eventType, toPayload(event), correlationId, actorId);
        try {
            EventOutboxMessage message = new EventOutboxMessage();
            message.setId(domainEvent.eventId());
            message.setAggregateId(event.getId().toString());
            message.setEventType(domainEvent.eventType());
            message.setPayload(objectMapper.writeValueAsString(domainEvent));
            message.setOccurredAt(domainEvent.occurredAt());
            repository.save(message);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Impossible de serialiser l'evenement " + event.getId(), exception);
        }
    }

    private DomainEventPayload toPayload(Event event) {
        return new DomainEventPayload(
                event.getId(),
                event.getPlaceId(),
                event.getOwnerUserId(),
                event.getTitle(),
                event.getDescription(),
                event.getStartAt(),
                event.getEndAt(),
                event.getStatus(),
                event.getVisibility(),
                event.getCoverMediaId(),
                event.isPublishToFeed(),
                event.isPublishToStory(),
                event.getGeography() == null ? null : event.getGeography().getCountryCode(),
                event.getGeography() == null ? null : event.getGeography().getLanguageCode(),
                event.getLocationName(),
                event.getGeography() == null ? null : event.getGeography().getLatitude(),
                event.getGeography() == null ? null : event.getGeography().getLongitude(),
                event.activityKind(),
                gallery(event.getId())
        );
    }

    /**
     * Le depot des medias d'un evenement (F1.6).
     *
     * <p>Injecte par MUTATEUR et {@code required = false}, comme le depot des
     * versions de billet ailleurs dans ce service : les tests qui construisent ce
     * publieur avec ses deux dependances d'origine continuent de passer, et un
     * contexte sans ce depot se comporte exactement comme avant -- la galerie est
     * alors vide et le consommateur retombe sur la couverture.</p>
     */
    private com.yeyamo_mobile.api.event_service.repository.EventMediaRepository eventMedia;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setEventMedia(
            com.yeyamo_mobile.api.event_service.repository.EventMediaRepository value) {
        this.eventMedia = value;
    }

    /**
     * La galerie, dans l'ordre d'affichage.
     *
     * <p>Lue par le depot et non par {@code event.getMedia()} : la collection est
     * paresseuse et {@code open-in-view} vaut faux. Une requete de plus par
     * message publie, ce qui est negligeable -- un evenement n'est publie
     * qu'une fois.</p>
     */
    private java.util.List<UUID> gallery(UUID eventId) {
        if (eventMedia == null || eventId == null) {
            return java.util.List.of();
        }
        return eventMedia.findByEventIdOrderByPositionAsc(eventId).stream()
                .map(com.yeyamo_mobile.api.event_service.models.EventMedia::getMediaId)
                .filter(java.util.Objects::nonNull)
                .toList();
    }
}
