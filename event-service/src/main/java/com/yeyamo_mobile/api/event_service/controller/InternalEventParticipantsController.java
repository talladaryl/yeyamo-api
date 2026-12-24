package com.yeyamo_mobile.api.event_service.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.yeyamo_mobile.api.event_service.enums.RegistrationStatus;
import com.yeyamo_mobile.api.event_service.repository.EventRegistrationRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRepository;

/**
 * Internal-only roster of an outing, used by messaging-service to build and
 * repair the outing group (RAPPORT_14 §9).
 *
 * <p>Event-service is the source of truth for registrations; messaging-service
 * only learns about them through Kafka, and an event that arrives before the
 * group exists used to be lost. This endpoint lets messaging-service ask for
 * the current roster instead of relying on message ordering.</p>
 *
 * <p>Protected exactly like {@link InternalEventReviewEligibilityController}:
 * an {@code X-Internal-Token} header compared with
 * {@code yeyamo.security.internal-token}, and the shared
 * {@code InternalServiceTokenFilter} in front of every {@code /internal/**}
 * path. The identifiers returned are {@code authUserId}, the same kind that
 * {@code organizerUserId} carries in the {@code event.published} Kafka
 * payload — both come from {@code Event.ownerUserId} / {@code
 * EventRegistration.userId}.</p>
 */
@RestController
@RequestMapping("/internal/events")
public class InternalEventParticipantsController {

    private final EventRepository events;
    private final EventRegistrationRepository registrations;
    private final String internalToken;

    public InternalEventParticipantsController(EventRepository events, EventRegistrationRepository registrations,
            @Value("${yeyamo.security.internal-token:${INTERNAL_SERVICE_TOKEN:}}") String internalToken) {
        this.events = events;
        this.registrations = registrations;
        this.internalToken = internalToken;
    }

    @GetMapping("/{eventId}/participants")
    public Participants participants(@PathVariable UUID eventId,
            @RequestHeader(value = "X-Internal-Token", required = false) String token) {
        requireToken(token);
        var event = events.findById(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found"));
        List<String> participantUserIds =
                registrations.findActiveUserIdsByEventId(eventId, RegistrationStatus.CANCELLED);
        return new Participants(eventId.toString(), event.getOwnerUserId(), participantUserIds,
                event.activityKind().name());
    }

    private void requireToken(String token) {
        if (internalToken == null || internalToken.isBlank() || !internalToken.equals(token)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Internal token required");
        }
    }

    /**
     * {@code activityKind} ajoute par T2-C : {@code OUTING} ou {@code EVENT}.
     *
     * <p>Ajout de champ OPTIONNEL en fin de record : un appelant qui l'ignore se
     * comporte comme avant. messaging-service s'en sert pour refuser le groupe
     * d'un EVENEMENT -- en V1 un evenement n'a pas de groupe de discussion -- sans
     * avoir a dupliquer la regle de classement, qui vit dans event-service.</p>
     */
    public record Participants(String eventId, String organizerUserId, List<String> participantUserIds,
            String activityKind) { }
}
