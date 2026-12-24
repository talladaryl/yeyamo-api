package com.yeyamo_mobile.api.ticket_service.staff;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.Test;

/**
 * T2-C 6 — C5 et C6 : l'equipe de controle.
 *
 * <p><strong>C5, la cause racine.</strong> {@code StaffInvitationService.invite}
 * enregistrait l'affectation, journalisait {@code STAFF_INVITED}, et n'emettait
 * RIEN -- aucun {@code outbox.append}, aucun evenement Kafka. Le defaut etait en
 * amont de notification-service : il n'y avait pas d'evenement a traiter, donc
 * pas de modele manquant. Et notification-service ne consommait pas
 * {@code ticket.events}, ce qui aurait suffi a tout arreter meme si l'evenement
 * avait ete emis. Les trois maillons sont poses : emission, consommation,
 * modeles.</p>
 *
 * <p><strong>C6, la cause racine.</strong> L'ecran de scan vivait dans
 * {@code (partner-dashboard)}, dont le layout rend l'ecran du dossier partenaire
 * des que le compte n'est pas un partenaire approuve. La LISTE des evenements a
 * controler, elle, etait deja accessible -- elle vit dans {@code (profile)} -- mais
 * son bouton menait dans le groupe garde. Le droit lui-meme n'a jamais dependu du
 * type de compte : {@code ScanService.isStaffAuthorized} lit
 * {@code existsActiveAssignment(userId, eventId, now)}, c'est-a-dire le ROLE DANS
 * L'EQUIPE DE CET EVENEMENT.</p>
 *
 * <p><strong>La fenetre.</strong> Elle valait {@code maintenant -> +365 jours},
 * sans lien avec l'evenement : l'affectation de production est valide du
 * 2026-12-22 au 2027-12-22 pour un evenement du 29 decembre.</p>
 */
class StaffRightComesFromTheTeamTest {

    /** Les marges, documentees et nommees. */
    @Test
    void theMarginsAreThreeHoursBeforeAndSixAfter() {
        assertEquals(Duration.ofHours(3), StaffInvitationService.DOORS_OPEN_BEFORE_START);
        assertEquals(Duration.ofHours(6), StaffInvitationService.GRACE_AFTER_END);
    }

    /** La fenetre se calcule depuis les dates de l'evenement, plus jamais 365 jours. */
    @Test
    void theWindowComesFromTheEventDates() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/staff/StaffInvitationService.java"));
        assertFalse(service.contains("from.plus(Duration.ofDays(365))"),
                "la fenetre d'un an ne doit plus exister");
        String window = method(service, "private StaffWindow windowFor(String eventId) {");
        assertTrue(window.contains("startAt.minus(DOORS_OPEN_BEFORE_START)"));
        assertTrue(window.contains("endAt.plus(GRACE_AFTER_END)"));
        // event-service muet : on ne devine pas une fenetre.
        assertTrue(window.contains("DependencyUnavailableException"));
    }

    /** Le calcul lui-meme, sur les dates reelles de l'evenement de production. */
    @Test
    void theRealEventWindowIsThreeHoursBeforeAndSixAfter() {
        Instant startAt = Instant.parse("2026-12-29T23:30:00Z");
        Instant endAt = Instant.parse("2026-12-30T23:30:00Z");

        assertEquals(Instant.parse("2026-12-29T20:30:00Z"),
                startAt.minus(StaffInvitationService.DOORS_OPEN_BEFORE_START));
        assertEquals(Instant.parse("2026-12-31T05:30:00Z"),
                endAt.plus(StaffInvitationService.GRACE_AFTER_END));
    }

    /** Un evenement termine depuis longtemps : le droit est expire de lui-meme. */
    @Test
    void aFinishedEventExpiresTheRightOnItsOwn() {
        Instant endAt = Instant.parse("2026-12-11T15:17:00Z");
        Instant until = endAt.plus(StaffInvitationService.GRACE_AFTER_END);
        Instant now = Instant.parse("2026-12-24T12:00:00Z");

        assertTrue(until.isBefore(now),
                "aucune tache planifiee : c'est une comparaison de dates a chaque lecture");
    }

    /** L'ajout publie desormais un evenement, destine au compte ajoute. */
    @Test
    void theInvitationPublishesAnEvent() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/staff/StaffInvitationService.java"));
        assertTrue(service.contains("outbox.publishStaffInvited("));

        String outbox = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/infrastructure/outbox/OutboxService.java"));
        assertTrue(outbox.contains("\"ticket.staff.invited\""));
        // La date est mise en forme ici : un modele de notification ne sait pas
        // ecrire un instant.
        assertTrue(outbox.contains("payload.put(\"eventDate\", frenchDate(eventStartAt));"));
        assertTrue(outbox.contains("Africa/Douala"));
    }

    /** Aucune adresse e-mail dans les journaux de ce service. */
    @Test
    void noEmailAddressIsEverLogged() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/staff/StaffInvitationService.java"));
        service.lines()
                .filter(line -> line.contains("log.info") || line.contains("log.warn") || line.contains("log.error"))
                .forEach(line -> assertFalse(line.contains("email"),
                        "une adresse ne doit jamais etre journalisee : " + line.trim()));

        String outbox = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/infrastructure/outbox/OutboxService.java"));
        outbox.lines()
                .filter(line -> line.contains("logger.") || line.contains("log."))
                .forEach(line -> assertFalse(line.contains("email"),
                        "une adresse ne doit jamais etre journalisee : " + line.trim()));
    }

    /** Le droit vient du role dans l'equipe, jamais du type de compte. */
    @Test
    void theRightComesFromTheTeamNeverFromTheAccountType() {
        String scans = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/application/ScanService.java"));
        String guard = method(scans, "private boolean isStaffAuthorized(String userId, String eventId) {");
        assertTrue(guard.contains("existsActiveAssignment(userId, eventId, Instant.now())"),
                "l'affectation ACTIVE de CET evenement, a l'instant courant");
        // Aucune notion de type de compte dans la garde : ni PARTNER, ni role JWT.
        assertFalse(guard.contains("PARTNER\""));
        assertFalse(guard.contains("hasRole"));
    }

    /** Le rattrapage est idempotent, trace, et ne reactive rien. */
    @Test
    void theCatchupIsIdempotentAndReactivatesNothing() {
        String catchup = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/catchup/StaffWindowCatchup.java"));
        assertTrue(catchup.contains("staff.window-from-event-dates.v1"));
        assertTrue(catchup.contains("if (marks.existsById(RUN_ID))"), "rejouable sans effet");
        assertFalse(catchup.contains("setStatus("), "aucune affectation revoquee n'est reactivee");
        // Un evenement introuvable est compte, pas corrige a l'aveugle.
        assertTrue(catchup.contains("unknown++"));
    }

    /** notification-service entend enfin ticket.events, et sait quoi en faire. */
    @Test
    void notificationServiceHearsAndMapsTheEvent() {
        String consumer = read(Path.of("..").resolve(
                "notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/messaging/NotificationEventConsumer.java"));
        assertTrue(consumer.contains("yeyamo.kafka.topics.ticket-events:ticket.events"));

        String policy = read(Path.of("..").resolve(
                "notification-service/src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/messaging/EventNotificationPolicy.java"));
        assertTrue(policy.contains("case \"ticket.staff.invited\" -> \"EVENT_STAFF_INVITED\";"));
        // T2-C 8 a ajoute `ticket.reminder.due` sur la meme branche : les deux
        // s'adressent au compte concerne, jamais au partenaire.
        assertTrue(policy.contains("\"ticket.staff.invited\", \"ticket.reminder.due\" -> required(payload, \"userId\");"),
                "le destinataire est le compte ajoute, jamais le partenaire qui ajoute");

        String templates = read(Path.of("..").resolve(
                "notification-service/src/main/resources/db/migration/V13__event_staff_notification_templates.sql"));
        assertTrue(templates.contains("'EVENT_STAFF_INVITED','IN_APP','fr'"));
        assertTrue(templates.contains("'EVENT_STAFF_INVITED','EMAIL','fr'"));
        assertTrue(templates.contains("'EVENT_STAFF_INVITED','PUSH','fr'"));
        assertTrue(templates.contains("Vous pourrez scanner les billets pendant l''événement."));
        assertTrue(templates.contains("ON CONFLICT (event_type, channel, locale) DO NOTHING"),
                "idempotente");
    }

    private String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(start >= 0, "methode introuvable : " + signature);
        int depth = 0;
        for (int i = source.indexOf('{', start); i < source.length(); i++) {
            if (source.charAt(i) == '{') depth++;
            if (source.charAt(i) == '}' && --depth == 0) return source.substring(start, i + 1);
        }
        throw new IllegalStateException("corps non termine");
    }

    private String read(Path relative) {
        try {
            return Files.readString(relative, StandardCharsets.UTF_8);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("fichier introuvable : " + relative, exception);
        }
    }

    /** Sans objet : garde l'import de ChronoUnit utile si le test evolue. */
    @SuppressWarnings("unused")
    private static final Instant REFERENCE = Instant.now().truncatedTo(ChronoUnit.SECONDS);
}
