package com.yeyamo_mobile.api.ticket_service.application;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.ticket_service.domain.model.TicketCategory;
import com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus;
import com.yeyamo_mobile.api.ticket_service.infrastructure.outbox.OutboxService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketTypeRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketEntity;

/**
 * Le rappel J-2 : chaque titulaire d'un billet actif est prevenu (T2-C 8).
 *
 * <p><strong>Ce qui manquait.</strong> Rien n'existait. Un billet obtenu des
 * semaines a l'avance restait dans « Mes billets » sans que rien ne vienne
 * rappeler la date, et le titulaire pouvait simplement oublier l'evenement.</p>
 *
 * <p><strong>L'heure.</strong> {@code 09:00} a l'heure de Douala, tous les jours.
 * Le fuseau est declare dans l'annotation elle-meme, et non deduit de celui de la
 * machine : un conteneur en UTC et un autre en Europe/Paris enverraient sinon a
 * deux heures differentes. Elle est surchargeable par
 * {@code yeyamo.tickets.scheduler.reminder-cron} sans nouvelle version.</p>
 *
 * <p><strong>Pourquoi pas de doublon.</strong> Le marquage
 * {@code tickets.reminder_sent_at} est pose par un {@code UPDATE ... WHERE
 * reminder_sent_at IS NULL}, qui ne modifie une ligne QUE pour la premiere
 * instance qui l'execute. L'envoi n'a lieu que si cet {@code UPDATE} a touche une
 * ligne. Deux instances de ticket-service, ou un redemarrage au milieu du
 * traitement, ne peuvent donc pas envoyer deux fois le meme rappel -- sans table
 * de verrous ni coordination externe.</p>
 *
 * <p><strong>Ce qui ne recoit rien.</strong> Un billet qui n'est pas
 * {@code VALID} -- annule, rembourse, revoque, expire, deja utilise -- n'est meme
 * pas lu par la requete. Un evenement annule ou introuvable est ecarte avant
 * l'envoi. Et un evenement a J-3 ou J-1 n'entre pas dans la fenetre.</p>
 *
 * <p><strong>Journaux.</strong> Aucune donnee personnelle : ni titulaire, ni
 * adresse, ni titre d'evenement. Seulement des comptes et des identifiants.</p>
 */
@Service
public class TicketReminderService {

    private static final Logger log = LoggerFactory.getLogger(TicketReminderService.class);

    /** La fenetre : l'evenement commence dans [2 jours, 3 jours[. */
    static final Duration REMINDER_LEAD = Duration.ofDays(2);

    private final SpringTicketRepository tickets;
    private final SpringTicketTypeRepository types;
    private final EventDetailsClient events;
    private final OutboxService outbox;

    public TicketReminderService(SpringTicketRepository tickets, SpringTicketTypeRepository types,
            EventDetailsClient events, OutboxService outbox) {
        this.tickets = tickets;
        this.types = types;
        this.events = events;
        this.outbox = outbox;
    }

    /** 09:00 a Douala, tous les jours. */
    @Scheduled(cron = "${yeyamo.tickets.scheduler.reminder-cron:0 0 9 * * *}", zone = "Africa/Douala")
    public void sendDueReminders() {
        try {
            sendOnce(Instant.now());
        } catch (RuntimeException failure) {
            // Un echec de tache ne doit pas remonter : les billets non marques
            // seront repris au prochain passage.
            log.warn("event=TICKET_REMINDER_POSTPONED reason={}", failure.getClass().getSimpleName());
        }
    }

    /**
     * Envoie les rappels dus a un instant donne, et rend leur nombre.
     *
     * <p>Separee de la tache planifiee pour etre appelable par un test sans
     * attendre 09:00.</p>
     */
    @Transactional
    public int sendOnce(Instant now) {
        List<TicketEntity> pending = tickets.findPendingReminders(TicketStatus.VALID);
        Map<String, EventDetailsClient.EventDetails> cache = new HashMap<>();
        int sent = 0;
        int skippedEvent = 0;
        for (TicketEntity ticket : pending) {
            EventDetailsClient.EventDetails details = resolve(ticket.getEventId(), cache);
            if (details == null || details.startAt() == null) {
                skippedEvent++;
                continue;
            }
            if (!isDue(details.startAt(), now)) {
                continue;
            }
            // Le verrou ET le marquage, en une seule ecriture conditionnelle.
            if (tickets.markReminderSent(ticket.getId(), now) == 0) {
                continue;
            }
            outbox.publishTicketReminder(ticket.getId().toString(), ticket.getEventId(),
                    ticket.getOwnerUserId(), categoryOf(ticket).name(), details.title(),
                    details.startAt(), details.locationName());
            sent++;
        }
        log.info("event=TICKET_REMINDERS_SENT examined={} sent={} unknownEvent={} leadDays={}",
                pending.size(), sent, skippedEvent, REMINDER_LEAD.toDays());
        return sent;
    }

    /** Vrai quand l'evenement commence dans [2 jours, 3 jours[ a partir de maintenant. */
    boolean isDue(Instant startAt, Instant now) {
        Instant from = now.plus(REMINDER_LEAD);
        Instant to = from.plus(Duration.ofDays(1));
        return !startAt.isBefore(from) && startAt.isBefore(to);
    }

    private EventDetailsClient.EventDetails resolve(String eventId,
            Map<String, EventDetailsClient.EventDetails> cache) {
        if (eventId == null) return null;
        if (cache.containsKey(eventId)) return cache.get(eventId);
        // Un evenement par appel, mis en cache : mille billets d'un meme evenement
        // ne font qu'une seule requete.
        EventDetailsClient.EventDetails details = events.find(eventId).orElse(null);
        cache.put(eventId, details);
        return details;
    }

    private TicketCategory categoryOf(TicketEntity ticket) {
        return types.findById(ticket.getTicketTypeId())
                .map(type -> type.category())
                .orElse(TicketCategory.STANDARD);
    }
}
