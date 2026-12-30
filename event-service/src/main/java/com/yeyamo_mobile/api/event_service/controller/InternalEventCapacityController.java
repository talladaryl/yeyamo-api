package com.yeyamo_mobile.api.event_service.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.repository.EventRepository;

/**
 * Ce que ticket-service doit savoir d'un evenement pour refuser des quantites de
 * billets au-dela de la capacite, et pour connaitre le partenaire proprietaire sans
 * le demander au client.
 *
 * <p>Protege par le filtre partage
 * {@code com.yeyamo.security.hardening.InternalServiceTokenFilter}, qui exige
 * l'en-tete {@code X-Internal-Token} devant tout chemin {@code /internal/**}.</p>
 */
@RestController
@RequestMapping("/internal/events")
public class InternalEventCapacityController {
    private final EventRepository events;

    public InternalEventCapacityController(EventRepository events) {
        this.events = events;
    }

    @GetMapping("/{id}/capacity")
    public EventCapacity capacity(@PathVariable UUID id) {
        Event event = events.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "EVENT_NOT_FOUND"));
        return new EventCapacity(event.getId(), event.getCapacity(),
                event.getPartnerId() == null ? null : event.getPartnerId().toString(),
                event.getOwnerUserId(), event.getStartAt(), event.getEndAt(),
                event.getGeography() == null ? null : event.getGeography().getCountryCode(),
                event.getTitle(), event.getPlaceId(), event.getLocationName(),
                event.getStatus() == null ? null : event.getStatus().name(),
                event.getCoverMediaId());
    }

    /**
     * {@code capacity} est nul quand le partenaire n'a pas fixe de plafond global.
     *
     * <p>{@code coverMediaId} est ajoute en FIN de record (F3.1) : aucun champ
     * existant ne bouge, et un appelant plus ancien l'ignore. Il sert a
     * « Mes billets », dont la carte n'avait ni nom ni image et affichait
     * l'identifiant de l'evenement.</p>
     */
    public record EventCapacity(UUID eventId, Integer capacity, String partnerId, String ownerUserId,
            java.time.Instant startAt, java.time.Instant endAt, String countryCode, String title,
            UUID placeId, String locationName, String status, UUID coverMediaId) {}
}
