package com.yeyamo_mobile.api.catalog_service.application;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.yeyamo_mobile.api.catalog_service.partner.PartnerStatusProjection;
import com.yeyamo_mobile.api.catalog_service.partner.PartnerStatusProjectionRepository;

/**
 * T2-B, STRIDE de la phase 1 : qui peut changer l'etat d'un actif du catalogue.
 *
 * <p><strong>Le trou ferme.</strong>
 * {@code PATCH /api/v1/catalog/assets/{id}/status} et
 * {@code DELETE /api/v1/catalog/assets/{id}} ne portaient aucun controle, et le
 * {@code SecurityConfig} du service ouvre {@code /api/v1/catalog/**} au role
 * {@code PARTNER}. N'importe quel partenaire pouvait archiver ou republier
 * l'actif d'un autre -- donc faire disparaitre d'Explorer l'etablissement d'un
 * concurrent, puisque l'index de decouverte suit le statut de l'actif.</p>
 *
 * <p><strong>Ces tests echouaient avant la correction</strong> : le garde
 * n'existait pas.</p>
 */
class CatalogAssetOwnershipTests {
    private PartnerStatusProjectionRepository partners;
    private CatalogAssetOwnership ownership;

    private final UUID myPartner = UUID.randomUUID();
    private final UUID otherPartner = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        partners = mock(PartnerStatusProjectionRepository.class);
        ownership = new CatalogAssetOwnership(partners);
        when(partners.findById(myPartner))
                .thenReturn(Optional.of(new PartnerStatusProjection(myPartner, "5", "APPROVED", Instant.now())));
        when(partners.findById(otherPartner))
                .thenReturn(Optional.of(new PartnerStatusProjection(otherPartner, "57", "APPROVED", Instant.now())));
    }

    private static Authentication account(String authUserId, String... roles) {
        return new UsernamePasswordAuthenticationToken(authUserId, "n/a",
                java.util.Arrays.stream(roles).map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList());
    }

    @Test
    @DisplayName("le propriétaire peut agir sur son propre actif")
    void theOwnerMayActOnItsOwnAsset() {
        assertDoesNotThrow(() -> ownership.requireAdminOrOwner(account("5", "PARTNER"), myPartner));
    }

    @Test
    @DisplayName("un autre partenaire est refusé — c'est le défaut corrigé")
    void anotherPartnerIsRefused() {
        CatalogException refused = assertThrows(CatalogException.class,
                () -> ownership.requireAdminOrOwner(account("5", "PARTNER"), otherPartner));

        assertEquals("CATALOG_ASSET_FORBIDDEN", refused.getCode());
    }

    @Test
    @DisplayName("un explorateur est refusé")
    void anExplorerIsRefused() {
        assertThrows(CatalogException.class,
                () -> ownership.requireAdminOrOwner(account("58", "USER"), myPartner));
    }

    @Test
    @DisplayName("un actif sans propriétaire est réservé aux administrateurs")
    void anAssetWithoutAnOwnerIsAdminOnly() {
        assertThrows(CatalogException.class,
                () -> ownership.requireAdminOrOwner(account("5", "PARTNER"), null));
        assertDoesNotThrow(() -> ownership.requireAdminOrOwner(account("1", "ADMIN"), null));
    }

    @Test
    @DisplayName("les trois rôles de la console gardent la main sur tout")
    void theThreeConsoleRolesKeepControl() {
        for (String role : List.of("ADMIN", "SUPER_ADMIN", "EDITOR")) {
            assertDoesNotThrow(() -> ownership.requireAdminOrOwner(account("1", role), otherPartner),
                    "le rôle " + role + " doit garder la main");
            assertEquals(true, ownership.isAdmin(account("1", role)));
        }
    }

    @Test
    @DisplayName("un partenaire inconnu de la projection ne débloque rien")
    void anUnknownPartnerUnlocksNothing() {
        UUID unknown = UUID.randomUUID();
        when(partners.findById(unknown)).thenReturn(Optional.empty());

        assertThrows(CatalogException.class,
                () -> ownership.requireAdminOrOwner(account("5", "PARTNER"), unknown));
    }

    @Test
    @DisplayName("une requête sans authentification est refusée")
    void anUnauthenticatedRequestIsRefused() {
        assertThrows(CatalogException.class, () -> ownership.requireAdminOrOwner(null, myPartner));
    }
}
