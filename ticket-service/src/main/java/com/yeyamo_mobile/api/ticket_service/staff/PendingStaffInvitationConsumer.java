package com.yeyamo_mobile.api.ticket_service.staff;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.ticket_service.application.TicketManagementService;
import com.yeyamo_mobile.api.ticket_service.application.EventDetailsClient;
import com.yeyamo_mobile.api.ticket_service.infrastructure.outbox.OutboxService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.EventStaffAssignmentEntity;

/**
 * Transforme une invitation en attente en affectation, des que le compte existe
 * (T2-D 5.1).
 *
 * <p><strong>Ce qu'il ferme.</strong> Un organisateur pouvait inviter une
 * adresse sans compte -- l'invitation etait gardee --, mais rien ne la reprenait
 * quand la personne s'inscrivait : elle serait restee en attente jusqu'a
 * l'evenement. Ce consommateur ecoute {@code user.created} et fait le lien.</p>
 *
 * <p><strong>La correspondance se fait sur une EMPREINTE.</strong> La table ne
 * garde pas l'adresse ({@link InvitedEmail}) : l'adresse recue dans l'evenement
 * est empreintee, et c'est l'empreinte qu'on cherche. Rien n'est journalise de
 * l'adresse, ni ici ni ailleurs.</p>
 *
 * <p><strong>Idempotent.</strong> {@code consume} ne rend vrai qu'une fois ; un
 * evenement rejoue ne cree donc pas une seconde affectation. Et
 * {@code TicketManagementService.assign} est lui-meme idempotent sur la paire
 * (evenement, compte).</p>
 *
 * <p><strong>Une invitation expiree ne donne rien.</strong> L'evenement est
 * passe : rejoindre son equipe de controle n'a plus d'objet. La ligne passe en
 * {@code EXPIRED} pour que la question ne se repose pas.</p>
 *
 * <p><strong>La fenetre est celle de T2-C.</strong> Debut moins trois heures, fin
 * plus six heures -- elle est relue au moment ou l'affectation est creee, donc
 * elle suit l'evenement s'il a ete deplace depuis l'invitation.</p>
 *
 * <p><strong>Seule une adresse PROUVEE consomme une invitation (H2 1.4).</strong>
 * Ce consommateur accorde un droit -- {@code ACCESS_CONTROLLER} sur un evenement
 * -- sur la seule foi d'une adresse. Or {@code user.created} part a l'inscription
 * par adresse + mot de passe AVANT que l'adresse soit verifiee
 * ({@code AuthService:204} precede {@code sendEmailVerificationOtp} en
 * {@code :205}, le compte est {@code PENDING}). N'importe qui pouvait donc
 * s'inscrire avec l'adresse d'un invite, recevoir son droit de controle, et
 * priver le vrai invite du sien -- l'invitation etant consommee, elle ne pouvait
 * plus etre honoree.
 *
 * <p>D'ou deux declencheurs, et deux seulement :</p>
 * <ul>
 *   <li>{@code user.created} <em>avec</em> {@code emailVerified = true} : le
 *       chemin OAuth, ou le fournisseur a deja prouve l'adresse
 *       ({@code AuthService:497-504}) ;</li>
 *   <li>{@code user.email_verified} : le chemin par code, quand la preuve
 *       arrive.</li>
 * </ul>
 *
 * <p>Un {@code user.created} sans le champ -- un evenement produit avant ce lot
 * -- ne consomme rien : en l'absence de preuve, on refuse. L'invitation reste en
 * attente et l'organisateur peut la renvoyer, le compte existant etant alors
 * resolu directement par {@code StaffInvitationService}.</p>
 */
@Component
public class PendingStaffInvitationConsumer {

    private static final Logger log = LoggerFactory.getLogger(PendingStaffInvitationConsumer.class);

    private final ObjectMapper mapper;
    private final PendingStaffInvitationRepository pending;
    private final TicketManagementService tickets;
    private final EventDetailsClient events;
    private final OutboxService outbox;

    public PendingStaffInvitationConsumer(ObjectMapper mapper, PendingStaffInvitationRepository pending,
            TicketManagementService tickets,
            @org.springframework.beans.factory.annotation.Autowired(required = false) EventDetailsClient events,
            @org.springframework.beans.factory.annotation.Autowired(required = false) OutboxService outbox) {
        this.mapper = mapper;
        this.pending = pending;
        this.tickets = tickets;
        this.events = events;
        this.outbox = outbox;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.user-events:user-events}",
            groupId = "${spring.kafka.consumer.group-id:ticket-service}-staff-invitations")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        String eventType = text(event, "eventType");
        // `user.identity_backfill` rejoue la meme identite SANS l'adresse : il ne
        // peut rien apparier, et le traiter ne ferait que du bruit.
        boolean created = "user.created".equals(eventType);
        boolean verified = "user.email_verified".equals(eventType);
        if (!created && !verified) {
            return;
        }
        JsonNode payload = event.path("payload");
        String authUserId = text(payload, "userId");
        String email = text(payload, "email");
        if (authUserId == null || email == null || email.isBlank()) {
            return;
        }
        // H2 1.4 : sans preuve de l'adresse, aucun droit. Sur `user.created` la
        // preuve est le champ `emailVerified` ; absent, il vaut faux.
        if (created && !payload.path("emailVerified").asBoolean(false)) {
            log.info("event=STAFF_INVITATION_AWAITING_EMAIL_PROOF authUserId={}", authUserId);
            return;
        }
        apply(authUserId, email);
    }

    /** Visible pour les tests : le travail, sans Kafka. */
    @Transactional
    public int apply(String authUserId, String email) {
        String emailHash = InvitedEmail.hash(email);
        if (emailHash.isEmpty()) {
            return 0;
        }
        List<PendingStaffInvitation> invitations =
                pending.findByEmailHashAndStatus(emailHash, PendingStaffInvitation.Status.PENDING);
        if (invitations.isEmpty()) {
            return 0;
        }
        Instant now = Instant.now();
        int applied = 0;
        for (PendingStaffInvitation invitation : invitations) {
            if (!invitation.usableAt(now)) {
                invitation.expire();
                pending.save(invitation);
                log.info("event=STAFF_INVITATION_EXPIRED invitationId={} eventId={}",
                        invitation.getId(), invitation.getEventId());
                continue;
            }
            if (grant(invitation, authUserId, now)) {
                applied++;
            }
        }
        return applied;
    }

    /**
     * Une invitation, devenue une affectation. Ne leve jamais : l'inscription
     * d'un compte ne doit pas echouer parce qu'une invitation ne peut pas etre
     * honoree, et la ligne reste alors en attente pour une prochaine fois.
     */
    private boolean grant(PendingStaffInvitation invitation, String authUserId, Instant now) {
        try {
            if (events == null) {
                // Sans les dates de l'evenement, on ne sait pas quand le droit
                // doit s'eteindre : ne rien accorder vaut mieux qu'un droit sans
                // fin, et l'invitation reste en attente.
                log.warn("event=STAFF_INVITATION_POSTPONED invitationId={} reason=EVENT_DETAILS_UNAVAILABLE",
                        invitation.getId());
                return false;
            }
            EventDetailsClient.EventDetails details = events.require(invitation.getEventId());
            Instant startAt = details.startAt();
            Instant endAt = details.endAt();
            Instant from = startAt != null
                    ? startAt.minus(StaffInvitationService.DOORS_OPEN_BEFORE_START) : now;
            Instant until = endAt != null
                    ? endAt.plus(StaffInvitationService.GRACE_AFTER_END)
                    : from.plus(java.time.Duration.ofDays(1));

            EventStaffAssignmentEntity assignment = tickets.assign(invitation.getEventId(),
                    invitation.getPartnerId(), authUserId, invitation.getRole(), from, until);
            if (!invitation.consume(authUserId, now)) {
                return false;
            }
            pending.save(invitation);
            log.info("event=STAFF_INVITATION_CONSUMED invitationId={} assignmentId={} eventId={} validUntil={}",
                    invitation.getId(), assignment.getId(), invitation.getEventId(), until);
            if (outbox != null) {
                // Le compte existe desormais : la notification lui est adressee
                // par son identifiant, sans adresse -- c'est le chemin ordinaire.
                outbox.publishStaffInvited(assignment.getId().toString(), invitation.getEventId(), authUserId,
                        null, invitation.getRole().name(), details.title(), startAt, from, until);
            }
            return true;
        } catch (RuntimeException failure) {
            log.warn("event=STAFF_INVITATION_POSTPONED invitationId={} reason={}",
                    invitation.getId(), failure.getClass().getSimpleName());
            return false;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
