package com.yeyamo_mobile.api.catalog_service.application.projection;

import java.util.UUID;

/**
 * L'identite d'origine d'un actif du catalogue, et RIEN d'autre (3b.2, incident
 * du 27/12).
 *
 * <p><strong>Pourquoi un DTO immuable, et non l'entite.</strong> La route
 * {@code /internal/catalog/assets/references} passait par
 * {@code CatalogAssetRepository.findAllById}, dont l'adaptateur mappe chaque
 * entite vers le domaine -- et ce mappage lit {@code mediaIds}
 * ({@code JpaCatalogAssetRepositoryAdapter:84}), une {@code @ElementCollection}
 * donc {@code LAZY}. Hors transaction, la premiere lecture levait
 * {@code LazyInitializationException}, en pleine serialisation : le client
 * recevait un 200 puis une reponse coupee, et le rattrapage de discovery echouait
 * en {@code ResourceAccessException}.</p>
 *
 * <p>Ce record ne porte que ce qu'une projection a besoin de savoir. Il est
 * construit par une requete JPQL a constructeur : aucune entite n'est chargee,
 * donc aucune collection ne peut etre touchee -- le defaut est ferme a la source,
 * et pas seulement contourne par une transaction.</p>
 *
 * <p><strong>Ce que P1 2 y a ajoute.</strong> Le pays et la position. Les sept
 * documents PLACE de discovery avaient {@code country_code} vide et
 * {@code location} nulle alors que {@code catalog_assets} portait les deux : le
 * rattrapage de discovery doit pouvoir les relire ici. Ce sont des donnees
 * PUBLIQUES d'un lieu publie -- un pays sur deux lettres et le point que la carte
 * d'Explorer affiche deja -- et non des donnees personnelles : rien ici ne
 * designe une personne.</p>
 *
 * <p>Toujours aucun nom, aucune adresse, aucune URL : le moins une route interne
 * rend, le moins elle peut fuiter.</p>
 */
public record CatalogAssetReference(UUID assetId, String source, String externalId, String status,
        String countryCode, Double latitude, Double longitude) {
}
