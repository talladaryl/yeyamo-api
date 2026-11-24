package com.yeyamo_mobile.api.place_service.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * Ce qu'event-service doit savoir d'un lieu pour s'y rattacher : son nom, son adresse,
 * ses coordonnées et son statut.
 *
 * <p>Le statut est rendu tel quel, sans filtrage : c'est à l'appelant de décider ce
 * qu'il accepte. event-service n'accepte qu'un lieu {@code PUBLISHED}.</p>
 *
 * <p>Protégée par le filtre partagé
 * {@code com.yeyamo.security.hardening.InternalServiceTokenFilter}, qui exige
 * l'en-tête {@code X-Internal-Token} devant tout chemin {@code /internal/**}.</p>
 */
@RestController
@RequestMapping("/internal/places")
public class InternalPlaceSummaryController {
    private final PlaceRepository places;

    public InternalPlaceSummaryController(PlaceRepository places) {
        this.places = places;
    }

    @GetMapping("/{id}/summary")
    public PlaceSummary summary(@PathVariable UUID id) {
        Place place = places.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "PLACE_NOT_FOUND"));
        return new PlaceSummary(place.getId(), place.getName(), place.getAddress(),
                place.getCity() == null ? null : place.getCity().getName(), place.getCountryCode(),
                place.getLatitude(), place.getLongitude(), place.getStatus().name());
    }

    public record PlaceSummary(UUID id, String name, String address, String city, String countryCode,
            Double latitude, Double longitude, String status) {}
}
