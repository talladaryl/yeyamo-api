package com.yeyamo_mobile.api.ticket_service.interfaces.rest;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.ticket_service.application.EventTicketSummaryService;

/**
 * Resume de billetterie pour event-service.
 *
 * <p>Protege comme les autres routes internes du projet : le filtre partage
 * {@code com.yeyamo.security.hardening.InternalServiceTokenFilter} exige
 * l'en-tete {@code X-Internal-Token} devant tout chemin {@code /internal/**}, et
 * refuse tout si aucun jeton n'est configure.</p>
 */
@RestController
@RequestMapping("/internal/tickets")
public class InternalTicketSummaryController {
    private final EventTicketSummaryService summaries;

    public InternalTicketSummaryController(EventTicketSummaryService summaries) {
        this.summaries = summaries;
    }

    @GetMapping("/events/{eventId}/summary")
    public EventTicketSummaryService.Summary summary(@PathVariable String eventId) {
        return summaries.summarize(eventId);
    }
}
