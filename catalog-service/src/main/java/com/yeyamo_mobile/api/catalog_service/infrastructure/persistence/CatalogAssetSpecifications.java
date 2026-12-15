package com.yeyamo_mobile.api.catalog_service.infrastructure.persistence;

import java.util.Locale;

import org.springframework.data.jpa.domain.Specification;

import com.yeyamo_mobile.api.catalog_service.domain.model.AssetStatus;
import com.yeyamo_mobile.api.catalog_service.domain.model.AssetType;

/**
 * Les filtres du catalogue public ({@code GET /api/v1/catalog/assets}).
 *
 * <p>C7 E2. La requete JPQL precedente ecrivait
 * {@code (:query is null or lower(a.name) like lower(concat('%', :query, '%')))}.
 * Un parametre String nul arrive sans type a PostgreSQL, qui le prend alors pour
 * un {@code bytea} et refuse la requete : {@code 42883 function lower(bytea) does
 * not exist}. Le catalogue repondait 500 des qu'un filtre etait absent -- donc a
 * chaque appel du tableau de bord d'administration, qui n'en envoie aucun.</p>
 *
 * <p>Un critere absent ne produit plus aucune condition. Le tri
 * ({@code updatedAt} decroissant), la limite et le DTO rendu sont inchanges.</p>
 */
public final class CatalogAssetSpecifications {

    private CatalogAssetSpecifications() {
    }

    private static final char ESCAPE = '\\';

    public static Specification<CatalogAssetEntity> of(AssetStatus status, AssetType type, String regionCode,
            String categoryCode, String query) {
        Specification<CatalogAssetEntity> specification = (root, criteria, builder) -> builder.conjunction();
        if (status != null) {
            specification = specification.and((root, criteria, builder) -> builder.equal(root.get("status"), status));
        }
        if (type != null) {
            specification = specification.and((root, criteria, builder) -> builder.equal(root.get("type"), type));
        }
        if (regionCode != null && !regionCode.isBlank()) {
            specification = specification.and(
                    (root, criteria, builder) -> builder.equal(root.get("regionCode"), regionCode));
        }
        if (categoryCode != null && !categoryCode.isBlank()) {
            specification = specification.and(
                    (root, criteria, builder) -> builder.equal(root.get("categoryCode"), categoryCode));
        }
        String term = query == null ? "" : query.trim();
        if (!term.isEmpty()) {
            String pattern = '%' + escape(term.toLowerCase(Locale.ROOT)) + '%';
            specification = specification.and((root, criteria, builder) -> builder.or(
                    builder.like(builder.lower(builder.coalesce(root.get("name"), "")), pattern, ESCAPE),
                    builder.like(builder.lower(builder.coalesce(root.get("description"), "")), pattern, ESCAPE)));
        }
        return specification;
    }

    /** Neutralise les jokers d'une recherche libre, comme cote partenaires. */
    static String escape(String term) {
        StringBuilder escaped = new StringBuilder(term.length() + 4);
        for (int index = 0; index < term.length(); index += 1) {
            char character = term.charAt(index);
            if (character == '%' || character == '_' || character == ESCAPE) escaped.append(ESCAPE);
            escaped.append(character);
        }
        return escaped.toString();
    }
}
