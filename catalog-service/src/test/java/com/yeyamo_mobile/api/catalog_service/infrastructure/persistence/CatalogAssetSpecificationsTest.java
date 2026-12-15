package com.yeyamo_mobile.api.catalog_service.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyChar;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.yeyamo_mobile.api.catalog_service.domain.model.AssetStatus;
import com.yeyamo_mobile.api.catalog_service.domain.model.AssetType;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

/**
 * C7 E2 — le catalogue public sans filtre ne produit aucune condition.
 *
 * <p>{@code GET /api/v1/catalog/assets} n'envoie aucun filtre depuis le tableau
 * de bord : {@code :query} arrivait nul et sans type, PostgreSQL le prenait pour
 * un {@code bytea} et refusait la requete ({@code function lower(bytea) does not
 * exist}). Seul {@code status}, toujours {@code PUBLISHED}, reste une
 * condition.</p>
 */
class CatalogAssetSpecificationsTest {

    @SuppressWarnings("unchecked")
    private final Root<CatalogAssetEntity> root = mock(Root.class);
    private final CriteriaQuery<?> query = mock(CriteriaQuery.class);
    private final CriteriaBuilder builder = mock(CriteriaBuilder.class);
    private final Predicate predicate = mock(Predicate.class);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        when(builder.conjunction()).thenReturn(predicate);
        when(builder.and(any(Predicate.class), any(Predicate.class))).thenReturn(predicate);
        when(builder.or(any(Predicate.class), any(Predicate.class))).thenReturn(predicate);
        when(builder.like(any(Expression.class), anyString(), anyChar())).thenReturn(predicate);
        when(builder.equal(any(Expression.class), any())).thenReturn(predicate);
        when(builder.lower(any(Expression.class))).thenReturn(mock(Expression.class));
        when(builder.coalesce(any(Expression.class), anyString())).thenReturn(mock(Expression.class));
        when(root.get(anyString())).thenReturn(mock(Path.class));
    }

    @Test
    @DisplayName("Le cas de production : seul le statut filtre")
    void onlyStatusFiltersInProduction() {
        assertNotNull(CatalogAssetSpecifications.of(AssetStatus.PUBLISHED, null, null, null, null)
                .toPredicate(root, query, builder));

        verify(builder).equal(any(Expression.class), eq(AssetStatus.PUBLISHED));
        verify(builder, never()).like(any(Expression.class), anyString(), anyChar());
        verify(root).get("status");
        verify(root, never()).get("type");
        verify(root, never()).get("regionCode");
        verify(root, never()).get("categoryCode");
    }

    @Test
    @DisplayName("Un filtre vide ou fait d'espaces ne filtre pas")
    void blankFiltersAreIgnored() {
        CatalogAssetSpecifications.of(AssetStatus.PUBLISHED, null, "  ", "", "   ")
                .toPredicate(root, query, builder);

        verify(builder, never()).like(any(Expression.class), anyString(), anyChar());
        verify(root, never()).get("regionCode");
        verify(root, never()).get("categoryCode");
    }

    @Test
    @DisplayName("Une recherche porte sur le nom et la description")
    void aSearchCoversNameAndDescription() {
        CatalogAssetSpecifications.of(AssetStatus.PUBLISHED, AssetType.PLACE, "LT", "museum", " Musee ")
                .toPredicate(root, query, builder);

        ArgumentCaptor<String> patterns = ArgumentCaptor.forClass(String.class);
        verify(builder, times(2)).like(any(Expression.class), patterns.capture(), anyChar());
        assertEquals("%musee%", patterns.getAllValues().get(0));
        verify(root).get("name");
        verify(root).get("description");
        verify(root).get("type");
        verify(root).get("regionCode");
        verify(root).get("categoryCode");
    }

    @Test
    @DisplayName("Les jokers sont neutralisés")
    void wildcardsAreEscaped() {
        assertEquals("50 \\% \\_ ok", CatalogAssetSpecifications.escape("50 % _ ok"));
    }
}
