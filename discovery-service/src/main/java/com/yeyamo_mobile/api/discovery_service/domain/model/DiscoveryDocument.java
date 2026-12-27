package com.yeyamo_mobile.api.discovery_service.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Canonical search document indexed in PostGIS / OpenSearch.
 * Extended to carry Culture & Artisan metadata.
 *
 * <p>Fields added for culture/artisan are nullable — legacy consumers
 * receive {@code null} for those fields and continue to work unchanged.</p>
 */
public record DiscoveryDocument(
        UUID id,
        String sourceId,
        DiscoveryType type,
        String title,
        String description,
        String categoryCode,
        String regionCode,
        String city,
        Double latitude,
        Double longitude,
        String authorId,
        double trendScore,
        boolean active,
        Instant publishedAt,
        Instant updatedAt,

        // --- Culture & Artisan extensions ---
        /** ISO-3166-1 alpha-2. */
        String countryCode,
        String adminLevel1Id,
        String cityId,
        /** Translated titles keyed by BCP-47 language tag, serialised as JSON. */
        String translatedTitlesJson,
        /** BCP-47 codes, comma-separated. */
        String languageCodes,
        String community,
        /** Comma-separated tag values. */
        String tags,
        /** Comma-separated material identifiers (artwork). */
        String materials,
        /** Comma-separated technique identifiers (artwork). */
        String techniques,
        String artisanId,
        /** PENDING / VERIFIED / REJECTED. */
        String verificationStatus,
        /** AVAILABLE / SOLD / ON_HOLD. */
        String availabilityStatus,
        BigDecimal priceMin,
        BigDecimal priceMax,
        /** Popularity signal – view count, interactions etc. Higher = more popular. */
        double popularitySignal,
        String launchVisibility,
        String aliases,
        /**
         * L'identifiant de l'element CHEZ SON PROPRIETAIRE (3b.1 b).
         *
         * <p><strong>Le defaut qu'il ferme.</strong> {@code sourceId} vaut
         * {@code "catalog:<assetId>"} : l'identifiant du CATALOGUE, et non celui
         * du lieu dans place-service. Le mobile ouvrait donc
         * {@code GET /api/v1/places/<assetId>} et recevait 404 -- « Hotel Mont
         * Febe » porte {@code 0e6838f8} au catalogue et {@code 30603b89} chez
         * place-service. La charge utile de {@code catalog.asset.synchronized}
         * porte pourtant {@code externalId}, qui est exactement cet
         * identifiant-la : il n'etait simplement pas conserve.</p>
         *
         * <p>Champ AJOUTE, jamais obligatoire : nul pour tout document projete
         * avant la migration, et l'appelant retombe alors sur {@code sourceId}
         * comme avant.</p>
         */
        String externalId,
        /**
         * L'image de couverture de l'element, telle que son proprietaire la
         * designe (3b.2 b).
         *
         * <p>L'identifiant du media, jamais une URL : une URL signee a une duree
         * de vie, et la stocker en base la rendrait fausse au bout de quelques
         * heures. L'URL est produite a la lecture, selon la regle de
         * media-service.</p>
         */
        String coverMediaId
) {
    public DiscoveryDocument {
        if (id == null)                                   throw new IllegalArgumentException("id is required");
        if (sourceId == null || sourceId.isBlank())       throw new IllegalArgumentException("sourceId is required");
        if (type == null)                                 throw new IllegalArgumentException("type is required");
        if (title == null || title.isBlank())             throw new IllegalArgumentException("title is required");
        if ((latitude == null) != (longitude == null))    throw new IllegalArgumentException("latitude and longitude must be provided together");
        if (latitude != null && (latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180))
            throw new IllegalArgumentException("Invalid coordinates");
        popularitySignal = Math.max(0, popularitySignal);
    }

    /**
     * Backwards-compatible constructor — no culture/artisan metadata.
     * Used by existing event consumers that were written before the extension.
     */
    public DiscoveryDocument(
            UUID id, String sourceId, DiscoveryType type,
            String title, String description,
            String categoryCode, String regionCode, String city,
            Double latitude, Double longitude, String authorId,
            double trendScore, boolean active,
            Instant publishedAt, Instant updatedAt) {
        this(id, sourceId, type, title, description,
             categoryCode, regionCode, city, latitude, longitude, authorId,
             trendScore, active, publishedAt, updatedAt,
             null, null, null, null, null, null, null, null, null, null, null, null, null, null, 0, "PUBLIC", null,
             null, null);
    }

    /**
     * La forme du catalogue : les champs communs, le PAYS, plus l'identifiant
     * d'origine et la couverture (3b, P1 a).
     *
     * <p>Ce sont les deux seules projections qui portent un identifiant d'origine
     * et une couverture -- un contenu ou une fiche de culture n'a ni l'un ni
     * l'autre.</p>
     *
     * <p><strong>P1 a. Pourquoi le pays est entre dans cette signature.</strong>
     * Cette forme passait {@code null} pour {@code countryCode}, alors que la
     * charge utile de {@code catalog.asset.synchronized} le porte depuis toujours
     * ({@code JpaCatalogOutboxAdapter:43}). Les sept documents PLACE de production
     * avaient donc {@code country_code} VIDE, pendant que {@code catalog_assets}
     * portait {@code CM} pour chacun. Or la recherche filtre sur le pays --
     * {@code (:country is null or d.country_code=:country)}
     * ({@code SpringDiscoveryDocumentRepository:45}) -- et
     * {@code DiscoveryController.resolveCountry:86} retombe sur la revendication
     * {@code countryCode} du jeton quand l'appelant n'en envoie pas : chaque
     * requete d'Explorer demandait donc {@code CM} et ne pouvait rien trouver.
     * Un champ laisse a {@code null} dans une surcharge de confort, et tout
     * l'onglet Explorer etait vide.</p>
     */
    public DiscoveryDocument(
            UUID id, String sourceId, DiscoveryType type,
            String title, String description,
            String categoryCode, String regionCode, String city,
            Double latitude, Double longitude, String authorId,
            double trendScore, boolean active,
            Instant publishedAt, Instant updatedAt,
            String countryCode, String externalId, String coverMediaId) {
        this(id, sourceId, type, title, description,
             categoryCode, regionCode, city, latitude, longitude, authorId,
             trendScore, active, publishedAt, updatedAt,
             countryCode, null, null, null, null, null, null, null, null, null, null, null, null, null, 0, "PUBLIC",
             null, externalId, coverMediaId);
    }

    public DiscoveryDocument(UUID id, String sourceId, DiscoveryType type, String title, String description,
            String categoryCode, String regionCode, String city, Double latitude, Double longitude, String authorId,
            double trendScore, boolean active, Instant publishedAt, Instant updatedAt, String countryCode,
            String adminLevel1Id, String cityId, String translatedTitlesJson, String languageCodes, String community,
            String tags, String materials, String techniques, String artisanId, String verificationStatus,
            String availabilityStatus, BigDecimal priceMin, BigDecimal priceMax, double popularitySignal) {
        this(id, sourceId, type, title, description, categoryCode, regionCode, city, latitude, longitude, authorId,
                trendScore, active, publishedAt, updatedAt, countryCode, adminLevel1Id, cityId,
                translatedTitlesJson, languageCodes, community, tags, materials, techniques, artisanId,
                verificationStatus, availabilityStatus, priceMin, priceMax, popularitySignal, "PUBLIC", null,
                null, null);
    }

    /**
     * La forme d'avant 3b : meme document, sans identifiant d'origine ni couverture.
     *
     * <p>Conservee pour les appelants qui n'en ont pas -- les projections de
     * culture et de contenu, qui n'ont ni l'un ni l'autre.</p>
     */
    public DiscoveryDocument(UUID id, String sourceId, DiscoveryType type, String title, String description,
            String categoryCode, String regionCode, String city, Double latitude, Double longitude, String authorId,
            double trendScore, boolean active, Instant publishedAt, Instant updatedAt, String countryCode,
            String adminLevel1Id, String cityId, String translatedTitlesJson, String languageCodes, String community,
            String tags, String materials, String techniques, String artisanId, String verificationStatus,
            String availabilityStatus, BigDecimal priceMin, BigDecimal priceMax, double popularitySignal,
            String launchVisibility, String aliases) {
        this(id, sourceId, type, title, description, categoryCode, regionCode, city, latitude, longitude, authorId,
                trendScore, active, publishedAt, updatedAt, countryCode, adminLevel1Id, cityId,
                translatedTitlesJson, languageCodes, community, tags, materials, techniques, artisanId,
                verificationStatus, availabilityStatus, priceMin, priceMax, popularitySignal, launchVisibility,
                aliases, null, null);
    }
}
