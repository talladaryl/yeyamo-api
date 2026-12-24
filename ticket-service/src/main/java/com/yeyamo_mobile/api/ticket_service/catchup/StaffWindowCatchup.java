package com.yeyamo_mobile.api.ticket_service.catchup;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.ticket_service.application.EventDetailsClient;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.EventStaffAssignmentEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringEventStaffAssignmentRepository;
import com.yeyamo_mobile.api.ticket_service.staff.StaffInvitationService;

/**
 * Recalcule la fenetre de controle des affectations existantes (T2-C 6.2).
 *
 * <p><strong>Le defaut corrige.</strong> {@code StaffInvitationService} posait
 * {@code validFrom = maintenant} et {@code validUntil = maintenant + 365 jours},
 * sans AUCUN lien avec les dates de l'evenement. L'affectation de production le
 * montre : valide du 2026-12-22 au 2027-12-22, pour un evenement du 29 decembre.
 * Un membre d'equipe pouvait donc scanner un an durant, et le droit ne
 * s'eteignait jamais de lui-meme.</p>
 *
 * <p>Les dates de l'evenement vivent dans event-service : une migration SQL ne
 * peut pas les lire. Le recalcul est donc fait au demarrage, une seule fois, et
 * {@code ticket_catchups} en garde la trace -- exactement comme
 * {@link CurrencyCatchup}.</p>
 *
 * <p><strong>Ce qui n'est pas touche.</strong> Une affectation revoquee garde son
 * statut : ce rattrapage ne reactive rien. Une affectation dont l'evenement est
 * introuvable est comptee et laissee telle quelle -- la corriger a l'aveugle
 * serait pire que de la signaler. Et la fenetre n'est REDUITE que vers les dates
 * reelles de l'evenement : aucune affectation ne gagne de droit, elles en
 * perdent.</p>
 */
@Component
public class StaffWindowCatchup implements ApplicationRunner {
    /** Change d'identifiant si un nouveau recalcul devient necessaire. */
    static final String RUN_ID = "staff.window-from-event-dates.v1";

    private static final Logger log = LoggerFactory.getLogger(StaffWindowCatchup.class);

    private final SpringEventStaffAssignmentRepository assignments;
    private final TicketCatchupRepository marks;
    private final EventDetailsClient events;

    public StaffWindowCatchup(SpringEventStaffAssignmentRepository assignments, TicketCatchupRepository marks,
            EventDetailsClient events) {
        this.assignments = assignments;
        this.marks = marks;
        this.events = events;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        try {
            recomputeOnce();
        } catch (RuntimeException failure) {
            // Un demarrage ne doit pas echouer pour un rattrapage : il sera retente.
            log.warn("event=STAFF_WINDOW_CATCHUP_POSTPONED reason={}", failure.getClass().getSimpleName());
        }
    }

    @Transactional
    public int recomputeOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        List<EventStaffAssignmentEntity> all = assignments.findAll();
        int changed = 0;
        int unknown = 0;
        for (EventStaffAssignmentEntity assignment : all) {
            if (assignment.getEventId() == null) {
                unknown++;
                continue;
            }
            var details = events.find(assignment.getEventId()).orElse(null);
            if (details == null || details.startAt() == null || details.endAt() == null) {
                unknown++;
                continue;
            }
            Instant from = details.startAt().minus(StaffInvitationService.DOORS_OPEN_BEFORE_START);
            Instant until = details.endAt().plus(StaffInvitationService.GRACE_AFTER_END);
            if (from.equals(assignment.getValidFrom()) && until.equals(assignment.getValidUntil())) {
                continue;
            }
            assignment.setValidFrom(from);
            assignment.setValidUntil(until);
            assignments.save(assignment);
            changed++;
        }
        marks.save(new TicketCatchup(RUN_ID, changed, all.size()));
        log.info("event=STAFF_WINDOW_CATCHUP_DONE runId={} examined={} changed={} unknownEvent={} doorsMarginHours={} graceHours={}",
                RUN_ID, all.size(), changed, unknown,
                StaffInvitationService.DOORS_OPEN_BEFORE_START.toHours(),
                Duration.ofSeconds(StaffInvitationService.GRACE_AFTER_END.toSeconds()).toHours());
        return changed;
    }
}
