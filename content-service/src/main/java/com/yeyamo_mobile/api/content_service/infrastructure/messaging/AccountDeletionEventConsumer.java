package com.yeyamo_mobile.api.content_service.infrastructure.messaging;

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
import com.yeyamo_mobile.api.content_service.application.PostApplicationService;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.ContentProcessedEventReceipt;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.ContentProcessedEventReceiptRepository;

/**
 * Les trois evenements de suppression de compte, cote content-service.
 *
 * <p>Masquage <strong>par auteur</strong> : une publication creee apres
 * {@code user.deletion_requested} par un jeton encore valide est invisible elle
 * aussi, parce que c'est l'auteur qui est marque et non chaque publication.</p>
 *
 * <p><strong>Rejouable</strong> : la table des recus ecarte un evenement deja
 * traite, et les trois operations sont de toute facon idempotentes.</p>
 */
@Component
public class AccountDeletionEventConsumer {
    private static final Logger log = LoggerFactory.getLogger(AccountDeletionEventConsumer.class);

    private static final String DELETION_REQUESTED = "user.deletion_requested";
    private static final String DELETION_CANCELLED = "user.deletion_cancelled";
    private static final String DELETED = "user.deleted";
    private static final Set<String> HANDLED = Set.of(DELETION_REQUESTED, DELETION_CANCELLED, DELETED);

    private final ObjectMapper mapper;
    private final PostApplicationService posts;
    private final ContentProcessedEventReceiptRepository receipts;

    public AccountDeletionEventConsumer(ObjectMapper mapper, PostApplicationService posts,
            ContentProcessedEventReceiptRepository receipts) {
        this.mapper = mapper;
        this.posts = posts;
        this.receipts = receipts;
    }

    @KafkaListener(
            id = "content-account-deletion",
            topics = "${yeyamo.kafka.topics.user-events:user-events}",
            groupId = "${spring.kafka.consumer.group-id:content-service}-account-deletion")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        String eventType = text(event, "eventType");
        if (eventType == null || !HANDLED.contains(eventType)) return;

        UUID eventId = UUID.fromString(required(event, "eventId"));
        if (receipts.existsById(eventId)) return;

        String authorId = text(event.path("payload"), "authUserId");
        if (authorId == null || authorId.isBlank()) {
            // Charge utile inexploitable : acquittee plutot que rejouee en
            // boucle. authUserId est la cle des publications.
            log.warn("event=CONTENT_ACCOUNT_DELETION_IGNORED eventType={} reason=NO_AUTH_USER_ID", eventType);
            receipt(eventId, eventType);
            return;
        }
        String correlationId = text(event, "correlationId");
        // La date de l'evenement, lue dans la charge utile puis dans
        // l'enveloppe : c'est elle qui permet d'ecarter un evenement arrive en
        // retard. Absente, les transitions gardent l'ancien comportement.
        Instant occurredAt = instant(event.path("payload"), "occurredAt");
        if (occurredAt == null) occurredAt = instant(event, "occurredAt");

        switch (eventType) {
            case DELETION_REQUESTED -> {
                boolean applied = posts.maskAuthor(authorId, occurredAt);
                log.info("event=CONTENT_AUTHOR_MASKED authorId={} applied={}", authorId, applied);
            }
            case DELETION_CANCELLED -> {
                boolean applied = posts.unmaskAuthor(authorId, occurredAt);
                log.info("event=CONTENT_AUTHOR_UNMASKED authorId={} applied={}", authorId, applied);
            }
            case DELETED -> {
                int deleted = posts.eraseAuthorContent(authorId, correlationId, occurredAt);
                log.info("event=CONTENT_AUTHOR_ERASED authorId={} posts={}", authorId, deleted);
            }
            default -> throw new IllegalStateException("Unreachable event type: " + eventType);
        }

        receipt(eventId, eventType);
    }

    private void receipt(UUID eventId, String eventType) {
        ContentProcessedEventReceipt row = new ContentProcessedEventReceipt();
        row.setEventId(eventId);
        row.setEventType(eventType);
        row.setProcessedAt(Instant.now());
        receipts.save(row);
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
            log.warn("event=CONTENT_ACCOUNT_DELETION_BAD_DATE field={}", field);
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
