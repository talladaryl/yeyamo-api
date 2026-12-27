package com.yeyamo_mobile.api.place_service.event;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.slf4j.MDC;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.models.PlaceMedia;
import com.yeyamo_mobile.api.place_service.models.PlaceSuggestion;
import com.yeyamo_mobile.api.place_service.outbox.PlaceOutboxMessage;
import com.yeyamo_mobile.api.place_service.outbox.PlaceOutboxRepository;
import org.springframework.security.core.context.SecurityContextHolder;

@Component
public class PlaceEventPublisher {

    private final ObjectMapper objectMapper;
    private final PlaceOutboxRepository repository;

    public PlaceEventPublisher(
            ObjectMapper objectMapper,
            PlaceOutboxRepository repository
    ) {
        this.objectMapper = objectMapper;
        this.repository = repository;
    }

    public void publishCreated(Place place) {
        publish(PlaceEvent.created(toPayload(place), correlationId(), actorId()));
    }

    public void publishUpdated(Place place) {
        publish(PlaceEvent.updated(toPayload(place), correlationId(), actorId()));
    }

    public void publishSuggestionCreated(PlaceSuggestion suggestion) {
        publishSuggestion(PlaceSuggestionEvent.created(suggestion.getId(), suggestion.getSubmitterUserId(),
                suggestion.getCountryCode(), correlationId(), actorId()));
    }

    public void publishSuggestionApproved(PlaceSuggestion suggestion) {
        publishSuggestion(PlaceSuggestionEvent.approved(suggestion.getId(), suggestion.getSubmitterUserId(),
                suggestion.getCanonicalPlaceId(), suggestion.getCountryCode(), suggestion.getName(), correlationId(), actorId()));
    }

    public void publishSuggestionRejected(PlaceSuggestion suggestion) {
        publishSuggestion(PlaceSuggestionEvent.rejected(suggestion.getId(), suggestion.getSubmitterUserId(),
                suggestion.getCountryCode(), suggestion.getName(), correlationId(), actorId()));
    }

    /**
     * La galerie du lieu, dans l'ordre d'affichage (P2 d).
     *
     * <p>Seuls les medias qui portent un identifiant de media-service sont
     * transmis : une entree historique n'ayant qu'une URL ne designe rien que le
     * catalogue puisse relire, et inventer un identifiant serait pire que de ne
     * rien envoyer.</p>
     *
     * <p>{@code place.getMedia()} est une collection d'entite : cette methode
     * n'est appelee que depuis une transaction ouverte -- les quatre appelants de
     * {@code publishUpdated} sont tous annotes {@code @Transactional}.</p>
     */
    private static List<UUID> mediaIdsOf(Place place) {
        if (place.getMedia() == null) {
            return List.of();
        }
        return place.getMedia().stream()
                .filter(media -> media.getMediaId() != null)
                .sorted(Comparator.comparing(media -> media.getDisplayOrder() == null ? 0 : media.getDisplayOrder()))
                .map(PlaceMedia::getMediaId)
                .toList();
    }

    private PlaceEventPayload toPayload(Place place) {
        List<UUID> mediaIds = mediaIdsOf(place);
        return new PlaceEventPayload(
                place.getId(),
                place.getPartnerId(),
                place.getName(),
                place.getSlug(),
                place.getDescription(),
                place.getLatitude(),
                place.getLongitude(),
                place.getCategory() != null ? place.getCategory().getSlug() : null,
                place.getRegion() != null ? place.getRegion().getCode() : null,
                place.getCity() != null ? place.getCity().getName() : null,
                place.getDistrict() != null ? place.getDistrict().getName() : null,
                place.getAddress(),
                place.getCountryCode(),
                place.getStatus() != null ? place.getStatus().name() : null,
                place.getUpdatedAt() != null ? place.getUpdatedAt() : place.getCreatedAt(),
                mediaIds.isEmpty() ? null : mediaIds.get(0),
                mediaIds
        );
    }

    private void publish(PlaceEvent event) {
        try {
            PlaceOutboxMessage message=new PlaceOutboxMessage();message.setId(event.eventId());
            message.setAggregateId(event.aggregateId());message.setEventType(event.eventType());
            message.setPayload(objectMapper.writeValueAsString(event));message.setOccurredAt(event.occurredAt());
            repository.save(message);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Impossible de serialiser l'evenement du lieu "+event.payload().placeId(),exception);
        }
    }

    private void publishSuggestion(PlaceSuggestionEvent event) {
        try {
            PlaceOutboxMessage message = new PlaceOutboxMessage();
            message.setId(event.eventId());
            message.setAggregateId(event.aggregateId());
            message.setEventType(event.eventType());
            message.setPayload(objectMapper.writeValueAsString(event));
            message.setOccurredAt(event.occurredAt());
            repository.save(message);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Impossible de serialiser l'evenement de suggestion "
                    + event.payload().suggestionId(), exception);
        }
    }

    private String correlationId() {
        String value = MDC.get("correlationId");
        return value == null || value.isBlank() ? UUID.randomUUID().toString() : value;
    }

    private String actorId() {
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        return authentication==null||!authentication.isAuthenticated()?"system":authentication.getName();
    }
}
