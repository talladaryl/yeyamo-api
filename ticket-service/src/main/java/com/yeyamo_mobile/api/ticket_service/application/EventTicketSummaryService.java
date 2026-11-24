package com.yeyamo_mobile.api.ticket_service.application;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketSaleConfigurationRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketTypeRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketSaleConfigurationEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketTypeEntity;

/**
 * Ce qu'event-service doit savoir de la billetterie d'un evenement pour decider
 * s'il peut encore etre publie, modifie ou depublie.
 *
 * <p>C'est la seule chose que ticket-service expose a event-service : des comptes,
 * pas des billets.</p>
 */
@Service
public class EventTicketSummaryService {
    private final SpringTicketSaleConfigurationRepository configurations;
    private final SpringTicketTypeRepository types;
    private final SpringTicketRepository tickets;

    public EventTicketSummaryService(SpringTicketSaleConfigurationRepository configurations,
            SpringTicketTypeRepository types, SpringTicketRepository tickets) {
        this.configurations = configurations;
        this.types = types;
        this.tickets = tickets;
    }

    @Transactional(readOnly = true)
    public Summary summarize(String eventId) {
        TicketSaleConfigurationEntity configuration = configurations.findByEventId(eventId).orElse(null);
        long issued = tickets.countIssuedForEvent(eventId);
        if (configuration == null) {
            return new Summary(eventId, 0, issued, List.of(), 0);
        }
        List<TicketTypeEntity> all = types.findBySaleConfigurationId(configuration.getId());
        List<TypeQuantity> quantities = all.stream()
                .map(type -> new TypeQuantity(type.getId(), type.getQuantityTotal(),
                        tickets.countIssuedForType(type.getId()), "ACTIVE".equals(type.getStatus())))
                .toList();
        int activeTypes = (int) quantities.stream().filter(TypeQuantity::active).count();
        int totalQuantity = quantities.stream().mapToInt(TypeQuantity::quantityTotal).sum();
        return new Summary(eventId, activeTypes, issued, quantities, totalQuantity);
    }

    public record TypeQuantity(UUID typeId, int quantityTotal, long issued, boolean active) {}

    public record Summary(String eventId, int activeTypeCount, long issuedCount, List<TypeQuantity> typeQuantities,
            int totalQuantity) {}
}
