package com.yeyamo_mobile.api.ticket_service.interfaces.rest;

import com.yeyamo_mobile.api.ticket_service.application.TicketManagementService;
import com.yeyamo_mobile.api.ticket_service.partner.PartnerStatusException;
import com.yeyamo_mobile.api.ticket_service.partner.PartnerStatusGuard;
import org.springframework.http.HttpStatus;
import java.util.Map;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketSaleConfigurationEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketTypeEntity;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tickets/events")
public class PublicTicketTypeController {
    private final TicketManagementService service;
    private final PartnerStatusGuard partnerStatus;

    public PublicTicketTypeController(TicketManagementService service, PartnerStatusGuard partnerStatus) {
        this.service = service;
        this.partnerStatus = partnerStatus;
    }

    /**
     * Les billets en vente pour un evenement, ou rien (C3 M5).
     *
     * <p>Un evenement SANS billetterie rend {@code 200} et une liste vide. Avant,
     * il rendait {@code 500} : {@code configurationForEvent} faisait
     * {@code .orElseThrow()} et le {@code NoSuchElementException} n'etait rattrape
     * par personne. Or c'est le cas normal -- toute sortie creee par un
     * explorateur n'a pas de billetterie -- et la page de l'evenement interroge
     * cette route a chaque ouverture.</p>
     *
     * <p>Ce n'est pas un masquage : « aucun billet » est une reponse vraie, et le
     * client l'affiche comme telle. Une billetterie qui existe mais dont le
     * partenaire est suspendu continue de rendre {@code 404 OFFER_UNAVAILABLE},
     * parce que la cacher est alors une decision, pas une absence.</p>
     */
    @GetMapping("/{eventId}/types")
    public AvailableTicketTypesResponse available(@PathVariable String eventId) {
        TicketSaleConfigurationEntity configuration = service.findConfigurationForEvent(eventId).orElse(null);
        if (configuration == null) {
            return new AvailableTicketTypesResponse(eventId, null, List.of(),
                    TicketManagementService.SalesState.NO_TICKETS.name());
        }
        // Billetterie d'un partenaire suspendu : l'offre n'existe plus pour le public.
        if (!partnerStatus.isApproved(configuration.getPartnerId())) {
            throw new PartnerStatusException("OFFER_UNAVAILABLE", "Cette offre n'est plus disponible",
                HttpStatus.NOT_FOUND, Map.of("status", "HIDDEN"));
        }
        // T2-C 4.4 : triees du niveau d'entree au plus eleve, pour que la feuille de
        // selection n'ait pas a le refaire et que l'ordre soit le meme partout.
        return new AvailableTicketTypesResponse(eventId, configuration.getCurrency(),
            service.availableTypes(eventId).stream()
                .sorted(java.util.Comparator.comparingInt(type -> type.category().ordinal()))
                .map(PublicTicketTypeController::response).toList(),
            // H2 1.2 : POURQUOI la liste est vide, quand elle l'est.
            //
            // Sans nom plutot qu'un 500 : `salesState` ne rend jamais nul (toutes
            // ses branches rendent une valeur), mais la route publique de la page
            // d'un evenement ne doit pas tomber pour un champ d'explication. Le
            // mobile retombe alors sur l'ancien comportement -- le champ est
            // optionnel (`ticketing-notice.ts`).
            nameOf(service.salesState(eventId)));
    }

    private static String nameOf(TicketManagementService.SalesState state) {
        return state == null ? null : state.name();
    }

    private static TicketTypeResponse response(TicketTypeEntity type) {
        return new TicketTypeResponse(type.getId(), type.getCode(), type.getName(), type.getDescription(),
            type.getPrice(), type.getQuantityTotal(), type.getQuantitySold(), type.getAvailableQuantity(),
            type.getStatus(), type.getSalesStartAt(), type.getSalesEndAt(), type.getAccessZone(),
            type.getGateInstructions(), type.category().name());
    }

    /**
     * {@code salesState} ajoute en dernier par H2 1.2 : ajout de champ OPTIONNEL.
     *
     * <p>Une liste vide avait quatre causes -- aucun billet propose, vente pas
     * encore ouverte, vente terminee, tout vendu -- et l'ecran les confondait en
     * « Aucun billet disponible ». Un partenaire lisait donc ce message pour un
     * billet gratuit avec cinq cents places libres. Les quatre valeurs sont
     * celles de {@code TicketManagementService.SalesState}.</p>
     */
    public record AvailableTicketTypesResponse(String eventId, String currency, List<TicketTypeResponse> tickets,
        String salesState) {}
    /** {@code category} ajoute en dernier par T2-C 4.1 : ajout de champ OPTIONNEL. */
    public record TicketTypeResponse(UUID id, String code, String name, String description,
        BigDecimal price, int quantityTotal, int quantitySold, int quantityAvailable, String status,
        Instant salesStartAt, Instant salesEndAt, String accessZone, String gateInstructions,
        String category) {}
}
