package com.yeyamo_mobile.api.ticket_service.interfaces.rest;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.ticket_service.application.EventDetailsClient;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.EventStaffAssignmentEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringEventStaffAssignmentRepository;

/**
 * Ce qu'un membre d'équipe voit : les événements dont il contrôle les billets, et
 * rien d'autre.
 *
 * <p>Il n'y a ici aucune donnée de vente, aucun montant et aucun acheteur : un
 * scanneur n'a besoin que de savoir où se présenter et de scanner.</p>
 */
@RestController
@RequestMapping("/api/v1/tickets/staff")
public class StaffEventsController {
    private final SpringEventStaffAssignmentRepository assignments;
    private final EventDetailsClient events;

    public StaffEventsController(SpringEventStaffAssignmentRepository assignments, EventDetailsClient events) {
        this.assignments = assignments;
        this.events = events;
    }

    @GetMapping("/me/events")
    public List<StaffEvent> mine(Authentication authentication) {
        Instant dayStart = Instant.now().minusSeconds(86_400);
        return assignments.findByUserIdOrderByCreatedAtDesc(authentication.getName()).stream()
                .filter(assignment -> "ACTIVE".equals(assignment.getStatus()))
                .filter(assignment -> assignment.getValidUntil() == null
                        || assignment.getValidUntil().isAfter(Instant.now()))
                .map(this::describe)
                .filter(event -> event != null)
                // Les événements terminés depuis plus d'un jour n'ont plus à être scannés.
                .filter(event -> event.endAt() == null || event.endAt().isAfter(dayStart))
                .sorted(Comparator.comparing(StaffEvent::startAt,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private StaffEvent describe(EventStaffAssignmentEntity assignment) {
        if (assignment.getEventId() == null) {
            // Affectation à tous les événements du partenaire : le modèle actuel exige
            // un eventId, ce cas n'existe donc pas en base. Voir le rapport.
            return null;
        }
        return events.find(assignment.getEventId())
                .map(details -> new StaffEvent(assignment.getEventId(), details.title(), details.startAt(),
                        details.endAt(), details.placeId(), details.locationName(),
                        assignment.getRole().name()))
                .orElse(null);
    }

    public record StaffEvent(String eventId, String title, Instant startAt, Instant endAt, UUID placeId,
            String locationName, String role) {}
}
