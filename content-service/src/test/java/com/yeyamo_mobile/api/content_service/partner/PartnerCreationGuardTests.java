package com.yeyamo_mobile.api.content_service.partner;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.yeyamo_mobile.api.content_service.application.ContentException;

/**
 * C5 K1.3 : un compte partenaire non validé ne crée ni publication ni story.
 *
 * <p><strong>Pourquoi le rôle du jeton ne peut pas servir de barrière.</strong>
 * {@code PARTNER} entre dans le jeton à l'approbation et n'en sort JAMAIS : un
 * partenaire suspendu le porte encore. Le rôle dit « ce compte agit en tant que
 * partenaire », le STATUT dit s'il en a le droit. Ces tests fixent cette
 * distinction.</p>
 */
class PartnerCreationGuardTests {

    private final PartnerStatusProjectionRepository partners = mock(PartnerStatusProjectionRepository.class);
    private final PartnerCreationGuard guard = new PartnerCreationGuard(partners);

    private static Authentication authentication(String... authorities) {
        return new UsernamePasswordAuthenticationToken("owner-1", "n/a",
                java.util.Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
    }

    private void projected(String status) {
        when(partners.count()).thenReturn(1L);
        when(partners.findByOwnerUserId("owner-1")).thenReturn(Optional.of(
                new PartnerStatusProjection(UUID.randomUUID(), "owner-1", status, Instant.now())));
    }

    // ---- 1. L'explorateur n'est pas concerné -------------------------------

    @Test
    @DisplayName("Un explorateur crée librement, et la projection n'est même pas lue")
    void anExplorerIsNotConcerned() {
        assertDoesNotThrow(() -> guard.requireCreationAllowed(authentication("ROLE_USER")));

        verify(partners, never()).findByOwnerUserId(anyString());
    }

    @Test
    @DisplayName("Une requête sans authentification n'est pas arbitrée ici")
    void anonymousIsNotArbitratedHere() {
        assertDoesNotThrow(() -> guard.requireCreationAllowed(null));
        verify(partners, never()).findByOwnerUserId(anyString());
    }

    // ---- 2. Le partenaire : seul APPROVED passe ----------------------------

    @Test
    @DisplayName("APPROVED : autorisé")
    void anApprovedPartnerMayCreate() {
        projected("APPROVED");

        assertDoesNotThrow(() -> guard.requireCreationAllowed(authentication("ROLE_PARTNER")));
    }

    @Test
    @DisplayName("Tout autre statut : 403 PARTNER_NOT_APPROVED")
    void anyOtherStatusIsRefused() {
        for (String status : List.of("DRAFT", "SUBMITTED", "UNDER_REVIEW", "NEEDS_INFO",
                "REQUIRES_CHANGES", "REJECTED", "SUSPENDED", "DELETED")) {
            projected(status);

            ContentException refusal = assertThrows(ContentException.class,
                    () -> guard.requireCreationAllowed(authentication("ROLE_PARTNER")),
                    "doit refuser : " + status);
            assertEquals("PARTNER_NOT_APPROVED", refusal.getCode());
        }
    }

    @Test
    @DisplayName("Un partenaire SUSPENDU porte encore le rôle, et il est refusé")
    void aSuspendedPartnerStillCarriesTheRoleAndIsRefused() {
        projected("SUSPENDED");

        assertEquals("PARTNER_NOT_APPROVED",
                assertThrows(ContentException.class,
                        () -> guard.requireCreationAllowed(authentication("ROLE_PARTNER"))).getCode());
    }

    @Test
    @DisplayName("Un partenaire absent de la projection est refusé, si elle n'est pas vide")
    void anUnknownPartnerIsRefused() {
        when(partners.count()).thenReturn(42L);
        when(partners.findByOwnerUserId("owner-1")).thenReturn(Optional.empty());

        assertEquals("PARTNER_NOT_APPROVED",
                assertThrows(ContentException.class,
                        () -> guard.requireCreationAllowed(authentication("ROLE_PARTNER"))).getCode());
    }

    // ---- 3. L'exception bornée : une projection vide -----------------------

    @Test
    @DisplayName("Projection ENTIEREMENT vide : autorisé, parce que refuser bloquerait tout le monde")
    void anEmptyProjectionDoesNotBlockEveryone() {
        when(partners.count()).thenReturn(0L);
        when(partners.findByOwnerUserId("owner-1")).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> guard.requireCreationAllowed(authentication("ROLE_PARTNER")));
    }

    @Test
    @DisplayName("L'exception ne vaut QUE pour une projection vide, jamais pour un partenaire manquant")
    void theExceptionIsBoundedToAnEmptyProjection() {
        when(partners.count()).thenReturn(1L);
        when(partners.findByOwnerUserId("owner-1")).thenReturn(Optional.empty());

        assertThrows(ContentException.class,
                () -> guard.requireCreationAllowed(authentication("ROLE_PARTNER")));
    }

    // ---- 4. Les comptes privilégiés ---------------------------------------

    @Test
    @DisplayName("Un administrateur ou un modérateur n'est pas soumis à cette barrière")
    void privilegedAccountsAreNotBlocked() {
        projected("SUSPENDED");

        for (String role : List.of("ROLE_ADMIN", "ROLE_SUPER_ADMIN", "ROLE_MODERATOR")) {
            assertDoesNotThrow(() -> guard.requireCreationAllowed(authentication("ROLE_PARTNER", role)),
                    "ne doit pas bloquer : " + role);
        }
    }

    // ---- 5. L'ordre des événements ----------------------------------------

    @Test
    @DisplayName("Un événement plus ancien ou rejoué ne fait pas revenir le statut en arrière")
    void anOlderEventNeverRewindsTheStatus() {
        Instant applied = Instant.parse("2026-12-05T10:00:00Z");
        PartnerStatusProjection projection =
                new PartnerStatusProjection(UUID.randomUUID(), "owner-1", "APPROVED", applied);

        assertEquals(false, projection.accepts(applied), "le meme instant : rejeu, ignore");
        assertEquals(false, projection.accepts(applied.minusSeconds(60)));
        assertEquals(false, projection.accepts(null));
        assertEquals(true, projection.accepts(applied.plusSeconds(1)));
    }
}
