package com.yeyamo_mobile.api.ticket_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.infrastructure.crypto.QrTokenService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.outbox.OutboxService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringEventStaffAssignmentRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketSaleConfigurationRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketScanRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketTypeRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketSaleConfigurationEntity;
import com.yeyamo_mobile.api.ticket_service.partner.PartnerStatusGuard;
import com.yeyamo_mobile.api.ticket_service.partner.PartnerStatusProjection;

/**
 * Qui peut scanner un billet : le partenaire propriétaire de l'événement et les
 * membres d'équipe dont l'affectation est active. Personne d'autre.
 *
 * <p>La décision appartient à {@code ScanService} et non à la configuration de
 * sécurité : l'autorisation {@code SCOPE_ticket:scan} qui gardait la route n'est
 * accordée par <strong>aucun</strong> rôle ({@code RoleAuthorities}), elle fermait
 * donc le scan à tout le monde.</p>
 */
class ScanAuthorizationTests {

    private static final String EVENT = "11111111-1111-4111-8111-111111111111";
    private static final String PARTNER = "22222222-2222-4222-8222-222222222222";

    private final SpringEventStaffAssignmentRepository staff = mock(SpringEventStaffAssignmentRepository.class);
    private final SpringTicketSaleConfigurationRepository configurations =
            mock(SpringTicketSaleConfigurationRepository.class);
    private final PartnerStatusGuard partnerStatus = mock(PartnerStatusGuard.class);

    private ScanService service;
    private Method isStaffAuthorized;

    @BeforeEach
    void setUp() throws Exception {
        service = new ScanService(mock(QrTokenService.class), mock(SpringTicketRepository.class),
                mock(SpringTicketScanRepository.class), staff, mock(SpringTicketTypeRepository.class),
                mock(OutboxService.class), configurations, partnerStatus);
        isStaffAuthorized = ScanService.class.getDeclaredMethod("isStaffAuthorized", String.class, String.class);
        isStaffAuthorized.setAccessible(true);

        TicketSaleConfigurationEntity configuration = new TicketSaleConfigurationEntity();
        configuration.setId(UUID.randomUUID());
        configuration.setEventId(EVENT);
        configuration.setPartnerId(PARTNER);
        when(configurations.findByEventId(EVENT)).thenReturn(Optional.of(configuration));
    }

    @Test
    @DisplayName("Un membre affecté scanne, sans aucun scope particulier")
    void assignedStaffMayScan() throws Exception {
        when(staff.existsActiveAssignment(eq("scanner-1"), eq(EVENT), any(Instant.class))).thenReturn(true);

        assertTrue(authorized("scanner-1"));
    }

    @Test
    @DisplayName("Le partenaire propriétaire scanne, même sans affectation à son nom")
    void owningPartnerMayScan() throws Exception {
        when(staff.existsActiveAssignment(anyString(), anyString(), any(Instant.class))).thenReturn(false);
        when(partnerStatus.byOwner("owner-1")).thenReturn(Optional.of(
                new PartnerStatusProjection(PARTNER, "owner-1", "APPROVED", Instant.now())));

        assertTrue(authorized("owner-1"));
    }

    @Test
    @DisplayName("Un autre partenaire ne scanne pas cet événement")
    void anotherPartnerIsRefused() throws Exception {
        when(staff.existsActiveAssignment(anyString(), anyString(), any(Instant.class))).thenReturn(false);
        when(partnerStatus.byOwner("owner-2")).thenReturn(Optional.of(
                new PartnerStatusProjection("33333333-3333-4333-8333-333333333333", "owner-2", "APPROVED",
                        Instant.now())));

        assertFalse(authorized("owner-2"));
    }

    @Test
    @DisplayName("Un compte quelconque est refusé")
    void anyOtherAccountIsRefused() throws Exception {
        when(staff.existsActiveAssignment(anyString(), anyString(), any(Instant.class))).thenReturn(false);
        when(partnerStatus.byOwner("curieux-1")).thenReturn(Optional.empty());

        assertFalse(authorized("curieux-1"));
    }

    @Test
    @DisplayName("Une affectation révoquée est refusée")
    void revokedAssignmentIsRefused() throws Exception {
        // `existsActiveAssignment` filtre sur le statut ACTIVE et la validite :
        // une affectation revoquee ne remonte pas, et le compte n'est pas partenaire.
        when(staff.existsActiveAssignment(eq("scanner-1"), eq(EVENT), any(Instant.class))).thenReturn(false);
        when(partnerStatus.byOwner("scanner-1")).thenReturn(Optional.empty());

        assertFalse(authorized("scanner-1"));
    }

    @Test
    @DisplayName("Sans billetterie configurée, le propriétaire ne peut pas être déduit")
    void withoutConfigurationOwnershipIsUnknown() throws Exception {
        when(staff.existsActiveAssignment(anyString(), anyString(), any(Instant.class))).thenReturn(false);
        when(configurations.findByEventId("event-sans-billetterie")).thenReturn(Optional.empty());

        assertEquals(false, isStaffAuthorized.invoke(service, "owner-1", "event-sans-billetterie"));
    }

    private boolean authorized(String userId) throws Exception {
        return (boolean) isStaffAuthorized.invoke(service, userId, EVENT);
    }
}
