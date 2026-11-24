package com.yeyamo_mobile.api.ticket_service.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.application.EventTicketSummaryService;
import com.yeyamo_mobile.api.ticket_service.application.TicketManagementService;
import com.yeyamo_mobile.api.ticket_service.domain.model.StaffRole;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketSaleConfigurationRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketTypeRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketSaleConfigurationEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketTypeEntity;

/**
 * L'équipe d'un partenaire : un seul rôle, et des recherches d'adresses limitées pour
 * qu'on ne puisse pas s'en servir pour savoir qui a un compte YeYamo.
 */
class StaffInvitationTests {

    private final TicketManagementService tickets = mock(TicketManagementService.class);
    private final StaffLookupAttemptRepository attempts = mock(StaffLookupAttemptRepository.class);

    private final StaffInvitationService service = new StaffInvitationService(tickets, attempts,
            "http://auth", "http://users", "jeton-de-test");

    @Test
    @DisplayName("Un partenaire ne peut attribuer que le contrôle des billets")
    void partnerMayOnlyGrantTheScannerRole() {
        service.requirePartnerRole(StaffRole.ACCESS_CONTROLLER);
        service.requirePartnerRole(null);

        for (StaffRole forbidden : List.of(StaffRole.EVENT_MANAGER, StaffRole.CASHIER, StaffRole.SUPERVISOR)) {
            assertThrows(StaffInvitationService.StaffRoleForbiddenException.class,
                    () -> service.requirePartnerRole(forbidden));
        }
    }

    @Test
    @DisplayName("Le rôle accordé est bien celui du contrôle des billets")
    void theGrantedRoleIsAccessController() {
        assertEquals(StaffRole.ACCESS_CONTROLLER, StaffInvitationService.PARTNER_ROLE);
    }

    @Test
    @DisplayName("Au-delà de vingt recherches par heure, la recherche est refusée")
    void lookupsAreRateLimited() {
        when(attempts.countSince(anyString(), any(Instant.class)))
                .thenReturn((long) StaffInvitationService.LOOKUPS_PER_HOUR);

        var refused = assertThrows(StaffInvitationService.StaffLookupRateLimitedException.class,
                () -> service.invite("partner-1", "scanneur@exemple.test", "event-1"));

        assertEquals(StaffInvitationService.LOOKUPS_PER_HOUR, refused.getLimit());
        // Aucune tentative enregistree, et surtout aucun appel a auth-service.
        verify(attempts, never()).save(any());
        verify(tickets, never()).assign(anyString(), anyString(), anyString(), any(), any(), any());
    }

    @Test
    @DisplayName("Sans jeton interne, la recherche est refusée plutôt que tentée")
    void lookupNeedsAnInternalToken() {
        StaffInvitationService withoutToken = new StaffInvitationService(tickets, attempts,
                "http://auth", "http://users", "   ");
        when(attempts.countSince(anyString(), any(Instant.class))).thenReturn(0L);

        assertThrows(StaffInvitationService.StaffLookupUnavailableException.class,
                () -> withoutToken.invite("partner-1", "scanneur@exemple.test", "event-1"));

        verify(tickets, never()).assign(anyString(), anyString(), anyString(), any(), any(), any());
    }

    // ------------------------------------------------- résumé de billetterie

    @Test
    @DisplayName("Le résumé compte les billets émis, pas les réservations en cours")
    void summaryCountsIssuedTicketsOnly() {
        SpringTicketSaleConfigurationRepository configs = mock(SpringTicketSaleConfigurationRepository.class);
        SpringTicketTypeRepository types = mock(SpringTicketTypeRepository.class);
        SpringTicketRepository ticketRepository = mock(SpringTicketRepository.class);

        TicketSaleConfigurationEntity configuration = new TicketSaleConfigurationEntity();
        configuration.setId(UUID.randomUUID());
        configuration.setEventId("event-1");
        when(configs.findByEventId("event-1")).thenReturn(java.util.Optional.of(configuration));

        TicketTypeEntity active = new TicketTypeEntity();
        active.setId(UUID.randomUUID());
        active.setQuantityTotal(50);
        active.setQuantityReserved(9);
        active.setStatus("ACTIVE");
        TicketTypeEntity inactive = new TicketTypeEntity();
        inactive.setId(UUID.randomUUID());
        inactive.setQuantityTotal(30);
        inactive.setStatus("INACTIVE");
        when(types.findBySaleConfigurationId(configuration.getId())).thenReturn(List.of(active, inactive));
        when(ticketRepository.countIssuedForEvent("event-1")).thenReturn(12L);
        when(ticketRepository.countIssuedForType(active.getId())).thenReturn(12L);
        when(ticketRepository.countIssuedForType(inactive.getId())).thenReturn(0L);

        var summary = new EventTicketSummaryService(configs, types, ticketRepository).summarize("event-1");

        assertEquals(12L, summary.issuedCount());
        // Les 9 places reservees ne comptent pas : aucune n'a produit de billet.
        assertEquals(1, summary.activeTypeCount());
        assertEquals(80, summary.totalQuantity());
        assertEquals(2, summary.typeQuantities().size());
    }

    @Test
    @DisplayName("Sans billetterie configurée, le résumé est vide plutôt qu'en erreur")
    void summaryIsEmptyWithoutConfiguration() {
        SpringTicketSaleConfigurationRepository configs = mock(SpringTicketSaleConfigurationRepository.class);
        SpringTicketRepository ticketRepository = mock(SpringTicketRepository.class);
        when(configs.findByEventId("event-2")).thenReturn(java.util.Optional.empty());
        when(ticketRepository.countIssuedForEvent("event-2")).thenReturn(0L);

        var summary = new EventTicketSummaryService(configs, mock(SpringTicketTypeRepository.class),
                ticketRepository).summarize("event-2");

        assertEquals(0, summary.activeTypeCount());
        assertEquals(0L, summary.issuedCount());
        assertEquals(0, summary.totalQuantity());
    }

    @Test
    @DisplayName("Les ventes sont comptées même sans billetterie configurée")
    void summaryReportsSalesWithoutConfiguration() {
        SpringTicketRepository ticketRepository = mock(SpringTicketRepository.class);
        when(ticketRepository.countIssuedForEvent("event-3")).thenReturn(3L);
        SpringTicketSaleConfigurationRepository configs = mock(SpringTicketSaleConfigurationRepository.class);
        when(configs.findByEventId("event-3")).thenReturn(java.util.Optional.empty());

        var summary = new EventTicketSummaryService(configs, mock(SpringTicketTypeRepository.class),
                ticketRepository).summarize("event-3");

        // Un evenement dont la configuration a disparu garde ses billets : le compte
        // vient des billets eux-memes, pas des types.
        assertEquals(3L, summary.issuedCount());
        verify(ticketRepository, never()).countIssuedForType(any());
    }
}
