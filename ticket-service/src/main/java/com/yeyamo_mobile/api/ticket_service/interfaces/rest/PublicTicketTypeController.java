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

    @GetMapping("/{eventId}/types")
    public AvailableTicketTypesResponse available(@PathVariable String eventId) {
        TicketSaleConfigurationEntity configuration = service.configurationForEvent(eventId);
        // Billetterie d'un partenaire suspendu : l'offre n'existe plus pour le public.
        if (!partnerStatus.isApproved(configuration.getPartnerId())) {
            throw new PartnerStatusException("OFFER_UNAVAILABLE", "Cette offre n'est plus disponible",
                HttpStatus.NOT_FOUND, Map.of("status", "HIDDEN"));
        }
        return new AvailableTicketTypesResponse(eventId, configuration.getCurrency(),
            service.availableTypes(eventId).stream().map(PublicTicketTypeController::response).toList());
    }

    private static TicketTypeResponse response(TicketTypeEntity type) {
        return new TicketTypeResponse(type.getId(), type.getCode(), type.getName(), type.getDescription(),
            type.getPrice(), type.getQuantityTotal(), type.getQuantitySold(), type.getAvailableQuantity(),
            type.getStatus(), type.getSalesStartAt(), type.getSalesEndAt(), type.getAccessZone(),
            type.getGateInstructions());
    }

    public record AvailableTicketTypesResponse(String eventId, String currency, List<TicketTypeResponse> tickets) {}
    public record TicketTypeResponse(UUID id, String code, String name, String description,
        BigDecimal price, int quantityTotal, int quantitySold, int quantityAvailable, String status,
        Instant salesStartAt, Instant salesEndAt, String accessZone, String gateInstructions) {}
}
