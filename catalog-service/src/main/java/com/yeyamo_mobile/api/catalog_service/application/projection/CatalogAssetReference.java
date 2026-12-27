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
 */
public record CatalogAssetReference(UUID assetId, String source, String externalId, String status) {
}
