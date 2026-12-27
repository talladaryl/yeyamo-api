package com.yeyamo_mobile.api.place_service.event;

import java.util.List;
import java.util.UUID;
import java.time.Instant;

/**
 * L'etat d'un lieu, tel qu'il part vers le catalogue.
 *
 * <p><strong>P2 d. Ce que la charge utile ne portait pas.</strong> Aucune image.
 * La galerie d'un lieu vivait dans {@code place_media} et n'allait nulle part :
 * {@code LegacyPlaceEventConsumer} ne pouvait donc rien transmettre, le catalogue
 * n'avait aucun media pour un actif de source {@code place-service}, et
 * {@code discovery_documents.cover_media_id} restait nul pour tous les lieux. Les
 * cartes d'Explorer n'avaient jamais d'image, quelle que soit la galerie du
 * lieu.</p>
 *
 * <p>{@code coverMediaId} est le PREMIER media par {@code display_order} : c'est
 * la convention de place-service, et la couverture que le partenaire choisit en
 * mettant une photo en tete. Jamais une URL -- seulement des identifiants.</p>
 */
public record PlaceEventPayload(
        UUID placeId,
        UUID partnerId,
        String name,
        String slug,
        String description,
        Double latitude,
        Double longitude,
        String category,
        String regionCode,
        String city,
        String district,
        String address,
        String countryCode,
        String status,
        Instant updatedAt,
        /** L'identifiant du media de couverture : le premier de la galerie (P2 d). */
        UUID coverMediaId,
        /** La galerie, dans l'ordre d'affichage. Jamais nulle : une liste vide. */
        List<UUID> mediaIds
) {
    public PlaceEventPayload {
        mediaIds = mediaIds == null ? List.of() : List.copyOf(mediaIds);
    }
}
