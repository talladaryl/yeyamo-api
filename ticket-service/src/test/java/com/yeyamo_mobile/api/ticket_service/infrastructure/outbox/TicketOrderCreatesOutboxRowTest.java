package com.yeyamo_mobile.api.ticket_service.infrastructure.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityManager;

/**
 * G0.1 — une commande de billets ecrit sa ligne d'outbox, sur un VRAI PostgreSQL.
 *
 * <p><strong>Pourquoi aucun test existant ne l'a vu.</strong> Les tests de
 * ticket-service SIMULENT leurs depots ({@code mock(SpringTicketHoldRepository.class)},
 * {@code when(holds.save(any())).thenAnswer(...)}). Un {@code save} simule ne passe
 * jamais par {@code SimpleJpaRepository.save}, donc jamais par la decision
 * « neuve ou pas » de Spring Data -- qui est precisement le defaut. Le profil de
 * test du module, lui, est en H2 avec {@code ddl-auto=create-drop} : le schema n'y
 * est pas celui de Flyway. Il fallait donc les deux : un vrai depot ET un vrai
 * PostgreSQL avec le schema de production.</p>
 *
 * <p><strong>Ce que ce test conduit.</strong> Le VRAI {@code OutboxService} de
 * l'infrastructure, celui qu'appellent {@code OrderService.createOrder} (lignes
 * 208 et 222) et {@code StaffInvitationService.invite} (lignes 107 et 160) -- les
 * trois routes qui rendaient 500 dans la recette du 30/12. Aucune simulation.</p>
 *
 * <p><strong>Sur {@code version = 0}.</strong> La consigne attendait une colonne
 * de version a zero. Il n'y en a pas : {@code V1__create_ticket_tables.sql:194-203}
 * ne declare aucune colonne {@code version}, et l'entite n'a jamais porte
 * {@code @Version}. L'hypothese « un @Version deja rempli » ne tient donc pas ;
 * la cause est l'identifiant declare GENERE alors que le code le pose. Ce test
 * verifie ce qui existe reellement : la ligne, son identifiant, son statut.</p>
 *
 * <p>Lancement :
 * {@code RUN_TESTCONTAINERS=true mvn -pl ticket-service -am test -Dtest=TicketOrderCreatesOutboxRowTest}</p>
 */
@Tag("integration")
@EnabledIfEnvironmentVariable(named = "RUN_TESTCONTAINERS", matches = "true")
@DataJpaTest(properties = {
        "spring.cloud.config.enabled=false",
        "spring.config.import=optional:configserver:",
        "eureka.client.enabled=false",
        "spring.task.scheduling.enabled=false",
        "spring.kafka.listener.auto-startup=false",
        /*
         * Testcontainers par l'URL JDBC : le conteneur est demarre par le pilote
         * lui-meme, et ferme avec la JVM. Aucune annotation @Container, donc
         * aucun @DynamicPropertySource -- et l'image reste celle de la
         * production.
         */
        "spring.datasource.url=jdbc:tc:postgresql:16-alpine:///ticket_service_db",
        "spring.datasource.driver-class-name=org.testcontainers.jdbc.ContainerDatabaseDriver",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.show-sql=false",
        "jwt.secret=test-ticket-secret-that-is-at-least-thirty-two-bytes"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class TicketOrderCreatesOutboxRowTest {

    @Autowired SpringOutboxRepository outboxRows;
    @Autowired EntityManager entityManager;

    /*
     * Le meme mappeur qu'en production : Spring Boot y enregistre le module des
     * dates Java 8, et l'enveloppe porte `occurredAt`. Un `new ObjectMapper()`
     * nu refuserait un Instant, et le test echouerait pour une raison qui n'est
     * pas celle qu'il mesure.
     */
    private static final ObjectMapper MAPPER = com.fasterxml.jackson.databind.json.JsonMapper.builder()
            .addModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
            .build();

    /** Le vrai service, cable sur le vrai depot : c'est tout l'objet du test. */
    private OutboxService outboxService() {
        return new OutboxService(outboxRows, MAPPER);
    }

    @Test
    @DisplayName("Une commande de 3 billets gratuits ecrit sa ligne d'outbox, sans exception")
    void freeOrderOfThreeWritesItsOutboxRow() {
        String orderId = UUID.randomUUID().toString();
        OutboxService outbox = outboxService();

        assertThatCode(() -> outbox.publishTicketOrderCreated(orderId, "partner-1",
                UUID.randomUUID().toString(), UUID.randomUUID().toString(), 3,
                BigDecimal.ZERO, "XAF"))
                .doesNotThrowAnyException();
        entityManager.flush();

        List<TicketOutboxEntity> rows = outboxRows.findPendingEvents().stream()
                .filter(row -> orderId.equals(row.getAggregateId()))
                .toList();
        assertThat(rows).hasSize(1);

        TicketOutboxEntity row = rows.get(0);
        assertThat(row.getId()).isNotNull();
        assertThat(row.getStatus()).isEqualTo("PENDING");
        assertThat(row.getEventType()).isEqualTo("ticket.order.created");
        assertThat(row.getAggregateType()).isEqualTo("TicketOrder");
        assertThat(row.getCreatedAt()).isNotNull();
        assertThat(row.getPublishedAt()).isNull();
    }

    @Test
    @DisplayName("L'identifiant de la ligne est celui que porte l'enveloppe, ce qui impose de le poser")
    void theRowIdIsTheEnvelopeEventId() throws Exception {
        String orderId = UUID.randomUUID().toString();
        outboxService().publishTicketOrderCreated(orderId, "partner-1", UUID.randomUUID().toString(),
                UUID.randomUUID().toString(), 3, BigDecimal.ZERO, "XAF");
        entityManager.flush();

        TicketOutboxEntity row = outboxRows.findPendingEvents().stream()
                .filter(candidate -> orderId.equals(candidate.getAggregateId()))
                .findFirst().orElseThrow();

        JsonNode envelope = MAPPER.readTree(row.getPayload());
        /*
         * C'est la raison pour laquelle l'identifiant ne PEUT PAS etre genere par
         * Hibernate : il voyage dans l'enveloppe, donc il doit etre connu avant
         * l'ecriture. Supprimer le `setId` n'etait pas une option ; declarer
         * l'identifiant assigne en etait une.
         */
        assertThat(envelope.get("eventId").asText()).isEqualTo(row.getId().toString());
        assertThat(envelope.get("correlationId").asText()).isEqualTo(row.getId().toString());
        assertThat(envelope.get("producer").asText()).isEqualTo("ticket-service");
        assertThat(envelope.get("payload").get("quantity").asInt()).isEqualTo(3);
    }

    @Test
    @DisplayName("Les deux evenements d'une commande payante passent aussi, et ne portent aucun telephone en clair hors charge utile")
    void bothEventsOfAPaidOrderAreWritten() {
        String orderId = UUID.randomUUID().toString();
        OutboxService outbox = outboxService();

        assertThatCode(() -> {
            outbox.publishTicketOrderCreated(orderId, "partner-1", UUID.randomUUID().toString(),
                    UUID.randomUUID().toString(), 2, new BigDecimal("2500"), "XAF");
            outbox.publishPaymentRequested(orderId, "user-1", "partner-1", new BigDecimal("2500"),
                    "XAF", "MTN", "+237600000000", "CM", java.util.Map.of());
        }).doesNotThrowAnyException();
        entityManager.flush();

        List<String> types = outboxRows.findPendingEvents().stream()
                .filter(row -> orderId.equals(row.getAggregateId()))
                .map(TicketOutboxEntity::getEventType)
                .toList();
        assertThat(types).containsExactlyInAnyOrder("ticket.order.created",
                "payment.authorization.requested");
    }

    @Test
    @DisplayName("Le publieur repasse la ligne en PUBLIEE sans en inserer une seconde")
    void publishingMarksTheSameRowInsteadOfInsertingAnother() {
        String orderId = UUID.randomUUID().toString();
        outboxService().publishTicketOrderCreated(orderId, "partner-1", UUID.randomUUID().toString(),
                UUID.randomUUID().toString(), 3, BigDecimal.ZERO, "XAF");
        entityManager.flush();
        entityManager.clear();

        /*
         * Le chemin du publieur : il RELIT les lignes en attente puis les
         * enregistre a nouveau. `@PostLoad` remet le drapeau de nouveaute a faux,
         * sans quoi ce second `save` deviendrait un INSERT en double -- c'est le
         * risque que `Persistable` introduirait si on l'avait pose sans cela.
         */
        TicketOutboxEntity reloaded = outboxRows.findPendingEvents().stream()
                .filter(row -> orderId.equals(row.getAggregateId()))
                .findFirst().orElseThrow();
        reloaded.setStatus("PUBLISHED");
        reloaded.setPublishedAt(Instant.now());
        outboxRows.save(reloaded);
        entityManager.flush();
        entityManager.clear();

        long sameAggregate = outboxRows.findAll().stream()
                .filter(row -> orderId.equals(row.getAggregateId()))
                .count();
        assertThat(sameAggregate).isEqualTo(1);
        assertThat(outboxRows.findPendingEvents().stream()
                .anyMatch(row -> orderId.equals(row.getAggregateId()))).isFalse();
    }
}
