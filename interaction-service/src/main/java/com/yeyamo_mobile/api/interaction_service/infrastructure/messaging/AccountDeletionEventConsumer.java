package com.yeyamo_mobile.api.interaction_service.infrastructure.messaging;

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
import com.yeyamo_mobile.api.interaction_service.application.AccountLifecycleService;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.CommandReceiptEntity;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.SpringCommandReceiptRepository;

/**
 * Les trois evenements de suppression de compte, cote interaction-service.
 *
 * <p>L'idempotence s'appuie sur la table des recus de commande deja utilisee
 * par ce service, avec une operation dediee : rejouer un evenement ne change
 * rien. Les trois transitions sont de toute facon idempotentes.</p>
 */
@Component
public class AccountDeletionEventConsumer {
    private static final Logger log = LoggerFactory.getLogger(AccountDeletionEventConsumer.class);

    private static final String DELETION_REQUESTED = "user.deletion_requested";
    private static final String DELETION_CANCELLED = "user.deletion_cancelled";
    private static final String DELETED = "user.deleted";
    private static final Set<String> HANDLED = Set.of(DELETION_REQUESTED, DELETION_CANCELLED, DELETED);
    /** L'acteur enregistre dans le recu : ce n'est pas une personne. */
    private static final String SYSTEM_ACTOR = "system:account-deletion";

    private final ObjectMapper mapper;
    private final AccountLifecycleService lifecycle;
    private final SpringCommandReceiptRepository receipts;

    public AccountDeletionEventConsumer(ObjectMapper mapper, AccountLifecycleService lifecycle,
            SpringCommandReceiptRepository receipts) {
        this.mapper = mapper;
        this.lifecycle = lifecycle;
        this.receipts = receipts;
    }

    @KafkaListener(
            id = "interaction-account-deletion",
            topics = "${yeyamo.kafka.topics.user-events:user-events}",
            groupId = "${spring.kafka.consumer.group-id:interaction-service}-account-deletion")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        String eventType = text(event, "eventType");
        if (eventType == null || !HANDLED.contains(eventType)) return;

        String eventId = required(event, "eventId");
        if (receipts.findByIdempotencyKeyAndActorIdAndOperation(eventId, SYSTEM_ACTOR, eventType).isPresent()) {
            return;
        }

        JsonNode payload = event.path("payload");
        String authUserId = text(payload, "authUserId");
        if (authUserId == null || authUserId.isBlank()) {
            log.warn("event=INTERACTION_ACCOUNT_DELETION_IGNORED eventType={} reason=NO_AUTH_USER_ID", eventType);
            receipt(eventId, eventType);
            return;
        }

        Instant occurredAt = instant(payload, "occurredAt");
        if (occurredAt == null) occurredAt = instant(event, "occurredAt");
        String correlationId = text(event, "correlationId");

        switch (eventType) {
            case DELETION_REQUESTED -> log.info("event=INTERACTION_AUTHOR_MASKED authUserId={} applied={}",
                    authUserId, lifecycle.mask(authUserId, occurredAt));
            case DELETION_CANCELLED -> log.info("event=INTERACTION_AUTHOR_UNMASKED authUserId={} applied={}",
                    authUserId, lifecycle.unmask(authUserId, occurredAt));
            case DELETED -> log.info("event=INTERACTION_AUTHOR_ERASED authUserId={} relations={}",
                    authUserId, lifecycle.erase(authUserId, correlationId, occurredAt));
            default -> throw new IllegalStateException("Unreachable event type: " + eventType);
        }

        receipt(eventId, eventType);
    }

    private void receipt(String eventId, String eventType) {
        CommandReceiptEntity row = new CommandReceiptEntity();
        row.setId(UUID.randomUUID());
        row.setIdempotencyKey(eventId);
        row.setActorId(SYSTEM_ACTOR);
        row.setOperation(eventType);
        // result_id est NOT NULL dans interaction_command_receipts : il porte
        // normalement l'identifiant de l'objet produit. Ici il n'y en a pas, on
        // y met donc celui de l'evenement enregistre, qui est deja un UUID.
        row.setResultId(UUID.fromString(eventId));
        row.setChanged(true);
        row.setCreatedAt(Instant.now());
        receipts.save(row);
    }

    /**
     * Une date ISO-8601, ou un nombre de secondes.
     *
     * <p>Les deux formes sont acceptees : le mapper auto-configure de Spring
     * ecrit une chaine ISO-8601, mais un producteur mal configure ecrirait un
     * nombre, et la garde d'ordre ne doit pas se desactiver en silence.</p>
     */
    private Instant instant(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull()) return null;
        try {
            if (value.isNumber()) return Instant.ofEpochMilli(Math.round(value.asDouble() * 1000));
            return Instant.parse(value.asText());
        } catch (RuntimeException exception) {
            log.warn("event=INTERACTION_ACCOUNT_DELETION_BAD_DATE field={}", field);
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
