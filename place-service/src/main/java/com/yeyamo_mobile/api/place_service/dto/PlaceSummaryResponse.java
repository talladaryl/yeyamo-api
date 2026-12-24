package com.yeyamo_mobile.api.place_service.dto;

import java.util.UUID;

import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.models.Place;

public record PlaceSummaryResponse(
        UUID id,
        String name,
        String slug,
        Double latitude,
        Double longitude,
        String address,
        PlaceStatus status,
        String categoryName,
        Double distanceKm
) {
    public static PlaceSummaryResponse from(Place place) {
        return from(place, null);
    }

    /**
     * Le meme resume, avec la distance qui separe le lieu du point demande (T2-B 5.1).
     *
     * <p><strong>Le defaut corrige.</strong> {@code distanceKm} existait dans le
     * contrat depuis l'origine mais valait TOUJOURS {@code null}, y compris sur
     * {@code GET /places/nearby} ou la requete venait pourtant de trier les
     * lieux par distance. L'application ne pouvait donc rien afficher d'autre
     * qu'une liste sans repere : « Pres de vous » ne disait jamais a quelle
     * distance. Seul l'appel de proximite renseigne ce champ ; partout ailleurs
     * il reste {@code null}, puisqu'il n'y a aucun point de reference.</p>
     */
    public static PlaceSummaryResponse from(Place place, Double distanceKm) {
        return new PlaceSummaryResponse(
                place.getId(),
                place.getName(),
                place.getSlug(),
                place.getLatitude(),
                place.getLongitude(),
                place.getAddress(),
                place.getStatus(),
                place.getCategory() != null ? place.getCategory().getName() : null,
                distanceKm
        );
    }
}
