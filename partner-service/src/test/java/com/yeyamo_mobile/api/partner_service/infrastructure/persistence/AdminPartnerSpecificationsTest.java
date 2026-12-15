package com.yeyamo_mobile.api.partner_service.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyChar;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.yeyamo_mobile.api.partner_service.domain.model.PartnerStatus;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

/**
 * C7 E1 — un critere absent ne produit AUCUNE condition.
 *
 * <p>C'est tout l'enjeu du correctif : l'ancienne requete ecrivait le filtre dans
 * le SQL ({@code (:status is null or p.status=:status)}) et PostgreSQL refusait
 * un parametre dont il ne pouvait pas deduire le type. Ici on verifie que le
 * constructeur de criteres n'est meme pas sollicite quand le filtre est absent :
 * le parametre n'existe pas, donc il n'y a plus rien a typer.</p>
 */
class AdminPartnerSpecificationsTest {

    @SuppressWarnings("unchecked")
    private final Root<PartnerEntity> root = mock(Root.class);
    private final CriteriaQuery<?> query = mock(CriteriaQuery.class);
    private final CriteriaBuilder builder = mock(CriteriaBuilder.class);
    private final Predicate predicate = mock(Predicate.class);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        when(builder.conjunction()).thenReturn(predicate);
        when(builder.and(any(Predicate.class), any(Predicate.class))).thenReturn(predicate);
        when(builder.or(any(Predicate.class), any(Predicate.class), any(Predicate.class))).thenReturn(predicate);
        when(builder.like(any(Expression.class), anyString(), anyChar())).thenReturn(predicate);
        when(builder.equal(any(Expression.class), any())).thenReturn(predicate);
        when(builder.greaterThanOrEqualTo(any(Expression.class), any(Instant.class))).thenReturn(predicate);
        when(builder.lessThanOrEqualTo(any(Expression.class), any(Instant.class))).thenReturn(predicate);
        when(builder.lower(any(Expression.class))).thenReturn(mock(Expression.class));
        when(builder.coalesce(any(Expression.class), anyString())).thenReturn(mock(Expression.class));
        when(root.get(anyString())).thenReturn(mock(Path.class));
    }

    @Test
    @DisplayName("Le cas de production : aucun filtre, aucune condition")
    void noFilterProducesNoCondition() {
        // C'est exactement l'appel de la page : search="" et le reste absent.
        assertNotNull(AdminPartnerSpecifications.of("", null, null, null).toPredicate(root, query, builder));

        verify(builder, never()).like(any(Expression.class), anyString(), anyChar());
        verify(builder, never()).equal(any(Expression.class), any());
        verify(builder, never()).greaterThanOrEqualTo(any(Expression.class), any(Instant.class));
        verify(builder, never()).lessThanOrEqualTo(any(Expression.class), any(Instant.class));
    }

    @Test
    @DisplayName("Une recherche faite d'espaces ne filtre pas non plus")
    void blankSearchProducesNoCondition() {
        AdminPartnerSpecifications.of("   ", null, null, null).toPredicate(root, query, builder);
        verify(builder, never()).like(any(Expression.class), anyString(), anyChar());
    }

    @Test
    @DisplayName("Une recherche porte sur les trois champs, en minuscules")
    void aSearchCoversTheThreeFields() {
        AdminPartnerSpecifications.of("  BoNaNjo  ", null, null, null).toPredicate(root, query, builder);

        ArgumentCaptor<String> patterns = ArgumentCaptor.forClass(String.class);
        verify(builder, org.mockito.Mockito.times(3))
                .like(any(Expression.class), patterns.capture(), anyChar());
        assertTrue(patterns.getAllValues().stream().allMatch(pattern -> pattern.equals("%bonanjo%")),
                String.valueOf(patterns.getAllValues()));
        verify(root).get("tradeName");
        verify(root).get("legalName");
        verify(root).get("contactEmail");
    }

    @Test
    @DisplayName("Les jokers d'une recherche libre sont neutralisés")
    void wildcardsAreEscaped() {
        assertEquals("100 \\% de \\_test", AdminPartnerSpecifications.escape("100 % de _test"));
        assertEquals("c:\\\\dossier", AdminPartnerSpecifications.escape("c:\\dossier"));

        AdminPartnerSpecifications.of("%", null, null, null).toPredicate(root, query, builder);
        ArgumentCaptor<String> patterns = ArgumentCaptor.forClass(String.class);
        verify(builder, org.mockito.Mockito.atLeastOnce())
                .like(any(Expression.class), patterns.capture(), anyChar());
        // Sans échappement, « % » ramènerait tous les partenaires.
        assertEquals("%\\%%", patterns.getAllValues().get(0));
    }

    @Test
    @DisplayName("Chaque filtre présent produit sa condition, et elle seule")
    void everyPresentFilterProducesItsCondition() {
        Instant from = Instant.parse("2026-12-01T00:00:00Z");
        Instant to = Instant.parse("2026-12-15T00:00:00Z");

        AdminPartnerSpecifications.of(null, PartnerStatus.APPROVED, from, to).toPredicate(root, query, builder);

        verify(builder).equal(any(Expression.class), org.mockito.ArgumentMatchers.eq(PartnerStatus.APPROVED));
        verify(builder).greaterThanOrEqualTo(any(Expression.class), org.mockito.ArgumentMatchers.eq(from));
        verify(builder).lessThanOrEqualTo(any(Expression.class), org.mockito.ArgumentMatchers.eq(to));
        verify(builder, never()).like(any(Expression.class), anyString(), anyChar());
        verify(root).get("status");
        verify(root, org.mockito.Mockito.times(2)).get("createdAt");
    }

    @Test
    @DisplayName("Les comptes supprimés ne sont pas filtrés, comme avant")
    void deletedPartnersAreNotFiltered() {
        AdminPartnerSpecifications.of("", null, null, null).toPredicate(root, query, builder);
        // L'ancienne requête ne regardait pas `deleted_at` : ce lot corrige un 500,
        // il ne change aucun résultat.
        verify(root, never()).get("deletedAt");
    }
}
