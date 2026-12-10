package com.yeyamo_mobile.api.user_service.partner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * C5 K2 : qui porte le badge « partenaire certifié ».
 *
 * <p>Une seule règle, et elle est stricte : {@code APPROVED}. Un partenaire
 * suspendu perd son badge sans code particulier — il suffit que la règle ne
 * connaisse que ce statut. C'est ce que ces tests fixent, statut par statut,
 * pour qu'un ajout de statut côté serveur ne certifie jamais par défaut.</p>
 */
class PartnerCertificationServiceTests {

    private final PartnerStatusProjectionRepository partners = mock(PartnerStatusProjectionRepository.class);
    private final PartnerCertificationService certification = new PartnerCertificationService(partners);

    private static PartnerStatusProjection projection(String owner, String status) {
        return new PartnerStatusProjection(UUID.randomUUID(), owner, status, Instant.now());
    }

    @Test
    @DisplayName("APPROVED certifie ; tout autre statut, non")
    void onlyApprovedIsCertified() {
        when(partners.findByOwnerUserId("owner-1"))
                .thenReturn(Optional.of(projection("owner-1", "APPROVED")));
        assertTrue(certification.isCertified("owner-1"));

        for (String status : List.of("DRAFT", "SUBMITTED", "UNDER_REVIEW", "NEEDS_INFO",
                "REQUIRES_CHANGES", "REJECTED", "SUSPENDED", "DELETED")) {
            when(partners.findByOwnerUserId("owner-1"))
                    .thenReturn(Optional.of(projection("owner-1", status)));
            assertFalse(certification.isCertified("owner-1"), "ne doit pas certifier : " + status);
        }
    }

    @Test
    @DisplayName("Un partenaire SUSPENDU perd son badge")
    void aSuspendedPartnerLosesTheBadge() {
        // Le role `PARTNER` du jeton survit a une suspension : c'est pourquoi le
        // badge se decide sur le STATUT, et jamais sur le role.
        when(partners.findByOwnerUserId("owner-1"))
                .thenReturn(Optional.of(projection("owner-1", "SUSPENDED")));

        assertFalse(certification.isCertified("owner-1"));
    }

    @Test
    @DisplayName("Un compte inconnu de la projection n'est pas certifié")
    void anUnknownAccountIsNotCertified() {
        when(partners.findByOwnerUserId("owner-1")).thenReturn(Optional.empty());

        assertFalse(certification.isCertified("owner-1"));
    }

    @Test
    @DisplayName("Un identifiant absent ou vide ne touche pas la base")
    void aMissingIdentifierDoesNotQuery() {
        assertFalse(certification.isCertified(null));
        assertFalse(certification.isCertified(""));
        assertFalse(certification.isCertified("   "));

        verify(partners, never()).findByOwnerUserId(anyString());
    }

    @Test
    @DisplayName("Par lot : seuls les approuvés ressortent, en UNE requête")
    void theBatchReturnsOnlyApprovedOwners() {
        when(partners.findByOwnerUserIdIn(anyCollection())).thenReturn(List.of(
                projection("approuve-1", "APPROVED"),
                projection("en-revue", "UNDER_REVIEW"),
                projection("suspendu", "SUSPENDED"),
                projection("approuve-2", "APPROVED")));

        Set<String> certified = certification.certifiedAmong(
                List.of("approuve-1", "en-revue", "suspendu", "approuve-2", "inconnu"));

        assertEquals(Set.of("approuve-1", "approuve-2"), certified);
        // Une seule lecture pour tout le lot : le fil demande jusqu'a cinquante
        // auteurs d'un coup.
        verify(partners).findByOwnerUserIdIn(anyCollection());
    }

    @Test
    @DisplayName("Un lot vide ou ne contenant que du vide ne touche pas la base")
    void anEmptyBatchDoesNotQuery() {
        assertEquals(Set.of(), certification.certifiedAmong(null));
        assertEquals(Set.of(), certification.certifiedAmong(List.of()));
        assertEquals(Set.of(), certification.certifiedAmong(java.util.Arrays.asList(null, "", "  ")));

        verify(partners, never()).findByOwnerUserIdIn(anyCollection());
    }
}
