package com.yeyamo_mobile.api.user_service.infrastructure.messaging;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.user_service.application.AccountLifecycleService;

/**
 * Les trois evenements de suppression de compte, cote user-service.
 *
 * <p>Ecoute le meme sujet que {@link UserCreatedEventConsumer}
 * ({@code user-events}) mais dans un groupe de consommateurs distinct : les
 * deux consommateurs doivent voir tous les messages, et un echec de l'un ne
 * doit pas retenir l'autre. La reprise et la file de rebut sont celles du
 * service ({@code KafkaErrorConfig} : repli exponentiel puis
 * {@code <sujet>.DLT}).</p>
 *
 * <p><strong>Rejouable.</strong> Deux gardes se superposent : la table
 * {@code processed_events}, qui ecarte un evenement deja traite, et
 * l'idempotence des trois transitions elles-memes, qui rend un rejeu sans
 * effet meme si le receipt a ete perdu.</p>
 */
@Component
public class AccountDeletionEventConsumer {
    private static final Logger log = LoggerFactory.getLogger(AccountDeletionEventConsumer.class);

    private static final String DELETION_REQUESTED = "user.deletion_requested";
    private static final String DELETION_CANCELLED = "user.deletion_cancelled";
    private static final String DELETED = "user.deleted";
    private static final Set<String> HANDLED = Set.of(DELETION_REQUESTED, DELETION_CANCELLED, DELETED);

    private final ObjectMapper objectMapper;
    private final AccountLifecycleService lifecycle;
    private final ProcessedEventRepository processedEvents;

    public AccountDeletionEventConsumer(ObjectMapper objectMapper, AccountLifecycleService lifecycle,
            ProcessedEventRepository processedEvents) {
        this.objectMapper = objectMapper;
        this.lifecycle = lifecycle;
        this.processedEvents = processedEvents;
    }

    @KafkaListener(
            id = "user-account-deletion",
            topics = "${yeyamo.kafka.topics.user-events:user-events}",
            groupId = "${spring.kafka.consumer.group-id:user-service}-account-deletion")
    @Transactional
    public void consume(String rawEvent) throws Exception {
        JsonNode event = objectMapper.readTree(rawEvent);
        String eventType = text(event, "eventType");
        // Le sujet porte aussi user.created et les evenements d'administration :
        // ils sont acquittes sans analyse, pour ne pas bloquer la partition.
        if (eventType == null || !HANDLED.contains(eventType)) return;

        UUID eventId = UUID.fromString(required(event, "eventId"));
        if (processedEvents.existsById(eventId)) return;

        JsonNode payload = event.path("payload");
        String authUserId = text(payload, "authUserId");
        if (authUserId == null || authUserId.isBlank()) {
            // Charge utile inexploitable : acquittee plutot que rejouee en
            // boucle. L'identifiant est la seule cle dont ce service a besoin.
            log.warn("event=ACCOUNT_DELETION_EVENT_IGNORED eventType={} reason=NO_AUTH_USER_ID", eventType);
            processedEvents.save(new ProcessedEventEntity(eventId, eventType));
            return;
        }

        // La date de l'evenement, lue dans la charge utile puis dans
        // l'enveloppe : c'est elle qui permet d'ecarter un evenement arrive en
        // retard. Absente, les transitions gardent l'ancien comportement.
        Instant occurredAt = instant(payload, "occurredAt");
        if (occurredAt == null) occurredAt = instant(event, "occurredAt");

        switch (eventType) {
            case DELETION_REQUESTED -> lifecycle.maskForDeletion(authUserId, occurredAt);
            case DELETION_CANCELLED -> lifecycle.cancelDeletion(authUserId, occurredAt);
            case DELETED -> lifecycle.erase(authUserId, occurredAt);
            default -> throw new IllegalStateException("Unreachable event type: " + eventType);
        }

        processedEvents.save(new ProcessedEventEntity(eventId, eventType));
        log.info("event=ACCOUNT_DELETION_EVENT_APPLIED eventType={} authUserId={}", eventType, authUserId);
    }

    /**
     * Une date ISO-8601, ou un nombre de secondes.
     *
     * <p>Les deux formes sont acceptees : le mapper auto-configure de Spring
     * ecrit une chaine ISO-8601, mais un producteur mal configure ecrirait un
     * nombre, et la garde d'ordre ne doit pas se desactiver en silence pour
     * autant.</p>
     */
    private Instant instant(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull()) return null;
        try {
            if (value.isNumber()) return Instant.ofEpochMilli(Math.round(value.asDouble() * 1000));
            return Instant.parse(value.asText());
        } catch (RuntimeException exception) {
            log.warn("event=ACCOUNT_DELETION_EVENT_BAD_DATE field={}", field);
            return null;
        }
    }

    private String required(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
        return value;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
