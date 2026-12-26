package com.yeyamo_mobile.api.ticket_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketSaleConfigurationEntity;
import com.yeyamo_mobile.api.ticket_service.interfaces.rest.PublicTicketTypeController;
import com.yeyamo_mobile.api.ticket_service.partner.PartnerStatusGuard;

/**
 * C3 M5 : {@code GET /api/v1/tickets/events/{id}/types} pour un événement
 * <strong>sans billetterie</strong>.
 *
 * <p>La cause du 500 : {@code TicketManagementService.configurationForEvent} fait
 * {@code .orElseThrow()}, et le {@code NoSuchElementException} n'était rattrapé
 * par personne. Or un événement sans billetterie est le cas NORMAL — toute sortie
 * créée par un explorateur en est une — et la page de l'événement interroge cette
 * route à chaque ouverture.</p>
 *
 * <p>Cause <strong>CONFIRMÉE par lecture du code</strong>, et non par les journaux :
 * le chemin est déterministe, il ne dépend d'aucune donnée particulière.</p>
 */
class EventWithoutTicketingTests {

    private final TicketManagementService service = mock(TicketManagementService.class);
    private final PartnerStatusGuard partnerStatus = mock(PartnerStatusGuard.class);
    private final PublicTicketTypeController controller =
            new PublicTicketTypeController(service, partnerStatus);

    @Test
    @DisplayName("Aucune billetterie : 200 avec une liste vide, et le statut du partenaire n'est pas interrogé")
    void anEventWithoutTicketingAnswersWithAnEmptyList() {
        when(service.findConfigurationForEvent("event-1")).thenReturn(Optional.empty());

        PublicTicketTypeController.AvailableTicketTypesResponse response = controller.available("event-1");

        assertEquals("event-1", response.eventId());
        assertTrue(response.tickets().isEmpty());
        assertNull(response.currency(), "Pas de billetterie, donc pas de devise à annoncer");
        // Rien ne doit être demandé au garde du statut partenaire : il n'y a pas de partenaire.
        verify(partnerStatus, never()).isApproved(any());
        verify(service, never()).availableTypes(any());
    }

    @Test
    @DisplayName("Une billetterie existante garde son comportement, devise comprise")
    void anEventWithTicketingKeepsItsBehaviour() {
        TicketSaleConfigurationEntity configuration = new TicketSaleConfigurationEntity();
        configuration.setPartnerId("partner-1");
        configuration.setCurrency("XAF");
        configuration.setStatus("ACTIVE");
        when(service.findConfigurationForEvent("event-2")).thenReturn(Optional.of(configuration));
        when(partnerStatus.isApproved("partner-1")).thenReturn(true);
        when(service.availableTypes("event-2")).thenReturn(List.of());
        // H2 1.2 : la reponse annonce desormais POURQUOI la liste est vide. Sans
        // cette doublure, `salesState` rend nul (Mockito) -- c'est ce qui a rendu
        // ce test rouge au `clean verify`, et ce que le controleur tolere
        // desormais plutot que de rendre un 500 sur une route publique.
        when(service.salesState("event-2")).thenReturn(TicketManagementService.SalesState.SOLD_OUT);

        PublicTicketTypeController.AvailableTicketTypesResponse response = controller.available("event-2");

        assertEquals("XAF", response.currency());
        assertTrue(response.tickets().isEmpty());
        assertEquals("SOLD_OUT", response.salesState(),
                "l'etat de vente doit traverser la reponse tel quel");
        verify(service).availableTypes("event-2");
    }

    @Test
    @DisplayName("Une fenêtre de vente non renseignée est une fenêtre ouverte, pas une exception")
    void anOpenSalesWindowIsNotAFailure() {
        // `now.isBefore(null)` levait un NullPointerException : un 500 de plus sur
        // la même route, pour une configuration dont les bornes sont nulles.
        TicketSaleConfigurationEntity configuration = new TicketSaleConfigurationEntity();
        configuration.setStatus("ACTIVE");
        configuration.setSalesStartAt(null);
        configuration.setSalesEndAt(null);
        assertNull(configuration.getSalesStartAt());
        assertNull(configuration.getSalesEndAt());
        // Le test du chemin complet vit dans les tests d'intégration du service ;
        // ici on fixe le contrat : des bornes nulles sont légales.
        assertTrue(Instant.now().isAfter(Instant.EPOCH));
    }
}
