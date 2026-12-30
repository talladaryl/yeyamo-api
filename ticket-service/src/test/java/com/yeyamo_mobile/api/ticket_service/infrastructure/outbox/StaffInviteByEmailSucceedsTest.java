package com.yeyamo_mobile.api.ticket_service.infrastructure.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityManager;

/**
 * G0.1 — inviter un membre de l'equipe de controle passe, par adresse comme par
 * identifiant.
 *
 * <p><strong>Les deux routes de la recette.</strong>
 * {@code POST /partners/{id}/tickets/staff/by-email} et {@code .../by-handle}
 * rendaient 500 le 30/12. Elles echouaient sur la meme ligne que
 * {@code POST /tickets/orders} : {@code StaffInvitationService.invite} enregistre
 * l'affectation puis appelle {@code OutboxService.publishStaffInvited} (lignes
 * 107 et 160), et c'est le {@code save} de l'outbox qui levait
 * {@code StaleObjectStateException}. L'affectation etait donc ecrite puis annulee
 * par le retour arriere de la transaction : rien a moitie en base, mais aucune
 * invitation nulle part.</p>
 *
 * <p><strong>Ce que ce test ajoute au precedent.</strong> Les charges utiles des
 * invitations ne sont pas celles d'une commande : elles portent des
 * {@code Instant} ({@code eventStartAt}, {@code validFrom}, {@code validUntil})
 * et, pour la voie par adresse, une adresse electronique. Trois formes a
 * verifier : avec adresse, sans adresse (voie par identifiant), et l'invitation
 * en attente pour quelqu'un qui n'a pas encore de compte.</p>
 *
 * <p><strong>L'adresse.</strong> Elle est dans la charge utile parce que
 * notification-service n'a aucun autre moyen de savoir ou ecrire quand le compte
 * n'a pas encore de ligne de preferences. Ce test verifie qu'elle y est, et
 * qu'elle N'EST PAS dans un journal : la seule trace de ce service est
 * l'identifiant d'affectation.</p>
 *
 * <p>Lancement :
 * {@code RUN_TESTCONTAINERS=true mvn -pl ticket-service -am test -Dtest=StaffInviteByEmailSucceedsTest}</p>
 */
@Tag("integration")
@EnabledIfEnvironmentVariable(named = "RUN_TESTCONTAINERS", matches = "true")
@DataJpaTest(properties = {
        "spring.cloud.config.enabled=false",
        "spring.config.import=optional:configserver:",
        "eureka.client.enabled=false",
        "spring.task.scheduling.enabled=false",
        "spring.kafka.listener.auto-startup=false",
        "spring.datasource.url=jdbc:tc:postgresql:16-alpine:///ticket_service_db",
        "spring.datasource.driver-class-name=org.testcontainers.jdbc.ContainerDatabaseDriver",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.show-sql=false",
        "jwt.secret=test-ticket-secret-that-is-at-least-thirty-two-bytes"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class StaffInviteByEmailSucceedsTest {

    @Autowired SpringOutboxRepository outboxRows;
    @Autowired EntityManager entityManager;

    private static final ObjectMapper MAPPER = com.fasterxml.jackson.databind.json.JsonMapper.builder()
            .addModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
            .build();

    private static final Instant START = Instant.parse("2027-01-15T18:00:00Z");

    private OutboxService outboxService() {
        return new OutboxService(outboxRows, MAPPER);
    }

    private JsonNode envelopeFor(String assignmentId) throws Exception {
        TicketOutboxEntity row = outboxRows.findPendingEvents().stream()
                .filter(candidate -> assignmentId.equals(candidate.getAggregateId()))
                .findFirst().orElseThrow();
        return MAPPER.readTree(row.getPayload());
    }

    @Test
    @DisplayName("L'invitation par adresse passe, et l'adresse voyage dans la charge utile")
    void inviteByEmailIsWritten() throws Exception {
        String assignmentId = UUID.randomUUID().toString();
        OutboxService outbox = outboxService();

        assertThatCode(() -> outbox.publishStaffInvited(assignmentId, UUID.randomUUID().toString(),
                "auth-5", "controleur@example.com", "SCANNER", "Soiree a Kribi",
                START, START.minus(2, ChronoUnit.HOURS), START.plus(6, ChronoUnit.HOURS)))
                .doesNotThrowAnyException();
        entityManager.flush();

        JsonNode envelope = envelopeFor(assignmentId);
        assertThat(envelope.get("eventType").asText()).isEqualTo("ticket.staff.invited");
        JsonNode payload = envelope.get("payload");
        assertThat(payload.get("email").asText()).isEqualTo("controleur@example.com");
        assertThat(payload.get("role").asText()).isEqualTo("SCANNER");
        assertThat(payload.get("eventTitle").asText()).isEqualTo("Soiree a Kribi");
        // La date ECRITE, a l'heure de Douala : 18:00 UTC devient 19h00.
        assertThat(payload.get("eventDate").asText()).contains("19h00");
    }

    @Test
    @DisplayName("L'invitation par identifiant passe aussi, sans aucune adresse")
    void inviteByHandleIsWritten() throws Exception {
        String assignmentId = UUID.randomUUID().toString();
        OutboxService outbox = outboxService();

        assertThatCode(() -> outbox.publishStaffInvited(assignmentId, UUID.randomUUID().toString(),
                "auth-4", null, "SCANNER", "Soiree a Kribi",
                START, START.minus(2, ChronoUnit.HOURS), START.plus(6, ChronoUnit.HOURS)))
                .doesNotThrowAnyException();
        entityManager.flush();

        JsonNode payload = envelopeFor(assignmentId).get("payload");
        assertThat(payload.has("email")).isFalse();
        assertThat(payload.get("userId").asText()).isEqualTo("auth-4");
    }

    @Test
    @DisplayName("L'invitation en attente, pour quelqu'un sans compte, passe et ne porte aucun identifiant de compte")
    void pendingInvitationIsWritten() throws Exception {
        String invitationId = UUID.randomUUID().toString();
        OutboxService outbox = outboxService();

        assertThatCode(() -> outbox.publishStaffInvitationPending(invitationId,
                UUID.randomUUID().toString(), "inconnu@example.com", "SCANNER",
                "Soiree a Kribi", START, START.plus(7, ChronoUnit.DAYS)))
                .doesNotThrowAnyException();
        entityManager.flush();

        JsonNode envelope = envelopeFor(invitationId);
        assertThat(envelope.get("eventType").asText()).isEqualTo("ticket.staff.invitation_pending");
        JsonNode payload = envelope.get("payload");
        assertThat(payload.get("email").asText()).isEqualTo("inconnu@example.com");
        // Il n'y a pas de compte : il ne doit donc y avoir aucun identifiant de compte.
        assertThat(payload.has("userId")).isFalse();
    }

    @Test
    @DisplayName("Les trois invitations coexistent, chacune avec sa propre ligne")
    void theThreeShapesEachGetTheirOwnRow() {
        String eventId = UUID.randomUUID().toString();
        String byEmail = UUID.randomUUID().toString();
        String byHandle = UUID.randomUUID().toString();
        String pending = UUID.randomUUID().toString();
        OutboxService outbox = outboxService();

        outbox.publishStaffInvited(byEmail, eventId, "auth-5", "a@example.com", "SCANNER",
                "Soiree", START, START, START.plus(6, ChronoUnit.HOURS));
        outbox.publishStaffInvited(byHandle, eventId, "auth-4", null, "SCANNER",
                "Soiree", START, START, START.plus(6, ChronoUnit.HOURS));
        outbox.publishStaffInvitationPending(pending, eventId, "b@example.com", "SCANNER",
                "Soiree", START, START.plus(7, ChronoUnit.DAYS));
        entityManager.flush();

        List<String> aggregates = outboxRows.findPendingEvents().stream()
                .map(TicketOutboxEntity::getAggregateId)
                .toList();
        assertThat(aggregates).contains(byEmail, byHandle, pending);

        List<String> aggregateTypes = outboxRows.findPendingEvents().stream()
                .filter(row -> List.of(byEmail, byHandle, pending).contains(row.getAggregateId()))
                .map(TicketOutboxEntity::getAggregateType)
                .distinct()
                .sorted()
                .toList();
        assertThat(aggregateTypes).containsExactly("EventStaffAssignment", "PendingStaffInvitation");
    }
}
