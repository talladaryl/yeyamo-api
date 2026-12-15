package com.yeyamo_mobile.api.partner_service.infrastructure.persistence;

import java.time.Instant;
import java.util.Locale;

import org.springframework.data.jpa.domain.Specification;

import com.yeyamo_mobile.api.partner_service.domain.model.PartnerStatus;

/**
 * Les filtres de la liste d'administration des partenaires.
 *
 * <p>C7 E1. La requete JPQL precedente portait ses filtres dans le SQL lui-meme :
 * {@code (:status is null or p.status=:status)}. PostgreSQL recoit alors un
 * parametre dont il ne peut pas deduire le type -- un enum ou un instant nul
 * n'ont aucune forme textuelle -- et refuse la requete entiere avec
 * {@code 42P18 could not determine data type of parameter $5}. La liste des
 * partenaires repondait donc 500 des qu'un filtre etait absent, c'est-a-dire a
 * l'ouverture de la page.</p>
 *
 * <p>Un critere absent ne produit maintenant AUCUNE condition : le parametre
 * n'existe pas dans le SQL envoye, donc il n'y a plus rien a typer. C'est le
 * meme remede que celui deja en service dans
 * {@code AdminCatalogAssetService.search}.</p>
 */
public final class AdminPartnerSpecifications {

    private AdminPartnerSpecifications() {
    }

    /** Le caractere d'echappement des jokers, declare a PostgreSQL par {@code escape}. */
    private static final char ESCAPE = '\\';

    public static Specification<PartnerEntity> of(String search, PartnerStatus status, Instant from, Instant to) {
        Specification<PartnerEntity> specification = (root, query, builder) -> builder.conjunction();
        String term = search == null ? "" : search.trim();
        if (!term.isEmpty()) {
            String pattern = '%' + escape(term.toLowerCase(Locale.ROOT)) + '%';
            specification = specification.and((root, query, builder) -> builder.or(
                    builder.like(builder.lower(builder.coalesce(root.get("tradeName"), "")), pattern, ESCAPE),
                    builder.like(builder.lower(builder.coalesce(root.get("legalName"), "")), pattern, ESCAPE),
                    builder.like(builder.lower(builder.coalesce(root.get("contactEmail"), "")), pattern, ESCAPE)));
        }
        if (status != null) {
            specification = specification.and((root, query, builder) -> builder.equal(root.get("status"), status));
        }
        if (from != null) {
            specification = specification.and(
                    (root, query, builder) -> builder.greaterThanOrEqualTo(root.get("createdAt"), from));
        }
        if (to != null) {
            specification = specification.and(
                    (root, query, builder) -> builder.lessThanOrEqualTo(root.get("createdAt"), to));
        }
        // `deleted_at` n'etait pas filtre par la requete precedente : il ne l'est pas
        // davantage ici. Ce lot corrige un 500, il ne change aucun resultat.
        return specification;
    }

    /**
     * Neutralise les jokers d'une recherche libre.
     *
     * <p>Sans cela, une recherche sur {@code %} ramenerait tous les partenaires et
     * {@code _} n'importe quel caractere : l'utilisateur croirait a un filtre, et
     * la base ferait un balayage complet.</p>
     */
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
