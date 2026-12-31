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
        Double distanceKm,
        /**
         * Le nom de la ville, lisible (F1.4, preuve P3).
         *
         * <p>Il MANQUAIT dans ce resume, et c'est la cause de la ville reduite a
         * une lettre sur les cartes de « Pres de vous » : faute de ville,
         * l'application affichait l'ADRESSE a la place. Ajout en fin de record,
         * donc aucun champ existant ne bouge.</p>
         *
         * <p>Il n'est PAS lu depuis {@code place.getCity()} : la relation est
         * {@code LAZY} et {@code open-in-view} vaut faux, donc y toucher hors
         * transaction leverait une exception -- et dans la transaction, ce serait
         * une requete par lieu. Il vient d'une projection en une seule requete.</p>
         */
        String cityName,
        /**
         * La couverture, par son identifiant de media-service (F1.4).
         *
         * <p>Meme raison, meme traitement : {@code place.getMedia()} est une
         * collection {@code LAZY}. L'identifiant est prefere a l'URL, parce
         * qu'une URL signee expire alors que l'identifiant non -- et c'est lui
         * que le mobile donne a media-service pour obtenir une vignette.</p>
         */
        UUID coverMediaId,
        /**
         * Le SLUG de la categorie (T2b.1).
         *
         * <p><strong>Le defaut corrige.</strong> Le resume ne portait que
         * {@code categoryName}, c'est-a-dire le nom FRANCAIS. Le mobile ne
         * pouvait donc traduire la categorie qu'en comparant ce nom -- ce qui
         * casse des qu'un administrateur le corrige, et des que la casse ou
         * l'accent changent a la saisie. Le slug, lui, est unique en base et ne
         * bouge pas : c'est la seule cle de traduction sure.</p>
         *
         * <p>Champ AJOUTE en fin de record : aucun champ existant ne bouge, et
         * un client qui l'ignore lit le resume exactement comme avant.</p>
         */
        String categorySlug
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
        return from(place, distanceKm, null, null);
    }

    /**
     * Le resume complet, ville et couverture comprises (F1.4).
     *
     * <p>Les deux dernieres valeurs viennent de {@code PlaceCardProjection}, donc
     * d'une requete unique pour toute la liste. Nulles, le resume est exactement
     * celui d'avant : c'est ce que rend la surcharge a deux arguments, encore
     * utilisee la ou la carte n'a pas besoin de couverture.</p>
     */
    public static PlaceSummaryResponse from(Place place, Double distanceKm, String cityName, UUID coverMediaId) {
        return new PlaceSummaryResponse(
                place.getId(),
                place.getName(),
                place.getSlug(),
                place.getLatitude(),
                place.getLongitude(),
                place.getAddress(),
                place.getStatus(),
                place.getCategory() != null ? place.getCategory().getName() : null,
                distanceKm,
                cityName,
                coverMediaId,
                place.getCategory() != null ? place.getCategory().getSlug() : null
        );
    }
}
