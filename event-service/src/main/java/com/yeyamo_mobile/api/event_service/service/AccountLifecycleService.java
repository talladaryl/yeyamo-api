package com.yeyamo_mobile.api.event_service.service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.event_service.dto.EventStatusRequest;
import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.RegistrationStatus;
import com.yeyamo_mobile.api.event_service.models.AccountLifecycleState;
import com.yeyamo_mobile.api.event_service.models.DeactivatedOwner;
import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.models.EventRegistration;
import com.yeyamo_mobile.api.event_service.repository.DeactivatedOwnerRepository;
import com.yeyamo_mobile.api.event_service.repository.EventCreateIdempotencyRepository;
import com.yeyamo_mobile.api.event_service.repository.EventInvitationRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRegistrationRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRepository;

/**
 * Les trois transitions de la suppression de compte, vues des sorties.
 *
 * <p>Trois familles de données, comme le §5 des règles fonctionnelles le
 * demande :</p>
 * <ul>
 *   <li><strong>supprimées</strong> : les participations aux sorties à venir,
 *       les invitations, les clés d'idempotence de création ;</li>
 *   <li><strong>annulées</strong> : les sorties à venir créées par la personne,
 *       par le chemin d'annulation existant — qui prévient les participants ;</li>
 *   <li><strong>anonymisées</strong> : les sorties passées. Elles restent
 *       lisibles ; {@code ownerUserId} reste en place et c'est user-service qui
 *       rend « Compte supprimé ».</li>
 * </ul>
 *
 * <p>Contrairement à interaction-service et messaging-service, {@code masked}
 * <strong>reste vrai</strong> à l'effacement : une sortie n'appartient pas à la
 * conversation des autres, et la personne ne doit plus apparaître dans aucune
 * liste de participants.</p>
 */
@Service
public class AccountLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(AccountLifecycleService.class);
    /** L'acteur inscrit dans les journaux d'annulation : ce n'est pas une personne. */
    private static final String SYSTEM_ACTOR = "system:account-deletion";

    private final DeactivatedOwnerRepository lifecycles;
    private final EventRepository events;
    private final EventRegistrationRepository registrations;
    private final EventInvitationRepository invitations;
    private final EventCreateIdempotencyRepository idempotency;
    private final EventService eventService;

    public AccountLifecycleService(DeactivatedOwnerRepository lifecycles, EventRepository events,
            EventRegistrationRepository registrations, EventInvitationRepository invitations,
            EventCreateIdempotencyRepository idempotency, EventService eventService) {
        this.lifecycles = Objects.requireNonNull(lifecycles, "DeactivatedOwnerRepository est requis");
        this.events = events;
        this.registrations = registrations;
        this.invitations = invitations;
        this.idempotency = idempotency;
        this.eventService = eventService;
    }

    /**
     * Suppression demandée : la personne disparaît des listes de participants,
     * et ses sorties des listes publiques.
     *
     * <p>Rien n'est détruit, rien n'est annulé : une réactivation doit rendre
     * exactement l'état précédent, participations comprises.</p>
     *
     * @return vrai si l'état a bien été écrit
     */
    @Transactional
    public boolean mask(String userId, Instant occurredAt) {
        return apply(userId, occurredAt, true, false);
    }

    /** Suppression annulée : tout redevient visible tel quel. */
    @Transactional
    public boolean unmask(String userId, Instant occurredAt) {
        return apply(userId, occurredAt, false, false);
    }

    /**
     * Effacement : les participations à venir partent, les sorties à venir sont
     * annulées, les sorties passées restent.
     *
     * @return le nombre de sorties annulées
     */
    @Transactional
    public int erase(String userId, String correlationId, Instant occurredAt) {
        if (!apply(userId, occurredAt, true, true)) return 0;
        Instant now = Instant.now();

        // 1. Les participations à venir : le chemin existant décrémente le
        // compteur de la sortie et prévient son organisateur.
        List<EventRegistration> upcoming = registrations.findUpcomingOf(userId, RegistrationStatus.CANCELLED, now);
        for (EventRegistration registration : upcoming) {
            try {
                eventService.unregister(registration.getEvent().getId(), userId);
            } catch (RuntimeException failure) {
                // Une inscription déjà annulée entre-temps, ou une sortie
                // verrouillée : on continue, l'effacement ne doit pas s'arrêter
                // sur une participation.
                log.warn("event=EVENT_UNREGISTER_SKIPPED eventId={} reason={}",
                        registration.getEvent().getId(), failure.getClass().getSimpleName());
            }
        }

        // 2. Les sorties à venir qu'elle a créées : annulées par le chemin
        // existant, qui publie event.cancelled et event.participants.cancelled.
        List<Event> owned = events.findUpcomingByOwner(userId, now);
        int cancelled = 0;
        for (Event event : owned) {
            try {
                EventStatusRequest request = new EventStatusRequest();
                request.setStatus(EventStatus.CANCELLED);
                eventService.updateStatus(event.getId(), request, correlationId, SYSTEM_ACTOR, true);
                cancelled++;
            } catch (RuntimeException failure) {
                log.error("event=EVENT_CANCEL_FAILED eventId={} reason={}",
                        event.getId(), failure.getClass().getSimpleName());
            }
        }

        // 3. Les restes : invitations et clés d'idempotence.
        int removedInvitations = invitations == null ? 0 : invitations.deleteByUserIdOrInvitedBy(userId);
        int removedKeys = idempotency == null ? 0 : idempotency.deleteByOwnerUserId(userId);

        log.info("event=EVENT_ACCOUNT_ERASED userId={} unregistered={} cancelled={} invitations={} keys={}",
                userId, upcoming.size(), cancelled, removedInvitations, removedKeys);
        return cancelled;
    }

    /**
     * Écrit l'état de cycle de vie, si cet événement n'est pas périmé.
     *
     * <p>Ceinture par-dessus la bretelle de la clé de partition : un événement
     * antérieur au dernier appliqué est ignoré, et un compte effacé est
     * absorbant.</p>
     */
    private boolean apply(String userId, Instant occurredAt, boolean masked, boolean erased) {
        if (userId == null || userId.isBlank()) return false;
        AccountLifecycleState current = lifecycles.findById(userId)
                .map(DeactivatedOwner::toState)
                .orElse(AccountLifecycleState.UNKNOWN);
        if (!current.accepts(occurredAt)) return false;

        Instant cursor = occurredAt != null ? occurredAt : current.lastEventAt();
        DeactivatedOwner row = lifecycles.findById(userId)
                .orElseGet(() -> new DeactivatedOwner(userId, masked, erased, cursor));
        row.setMasked(masked);
        row.setErased(erased || current.erased());
        row.setLastEventAt(cursor);
        lifecycles.save(row);
        return true;
    }
}
