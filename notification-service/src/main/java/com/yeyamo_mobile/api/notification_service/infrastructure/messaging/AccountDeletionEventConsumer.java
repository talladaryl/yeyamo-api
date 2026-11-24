package com.yeyamo_mobile.api.notification_service.infrastructure.messaging;

import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.notification_service.application.AccountLifecycleService;

/**
 * Les trois evenements de suppression de compte, cote notifications.
 *
 * <p><strong>Rejouable</strong> : les trois operations sont des
 * {@code delete ... where}, sans effet sur un ensemble deja vide. Aucune garde
 * d'ordre n'est necessaire ici : il n'y a pas d'etat a inverser, seulement des
 * suppressions, et l'annulation ne restaure rien.</p>
 */
@Component
public class AccountDeletionEventConsumer {
    private static final Logger log = LoggerFactory.getLogger(AccountDeletionEventConsumer.class);

    private static final String DELETION_REQUESTED = "user.deletion_requested";
    private static final String DELETION_CANCELLED = "user.deletion_cancelled";
    private static final String DELETED = "user.deleted";
    private static final Set<String> HANDLED = Set.of(DELETION_REQUESTED, DELETION_CANCELLED, DELETED);

    private final ObjectMapper mapper;
    private final AccountLifecycleService lifecycle;

    public AccountDeletionEventConsumer(ObjectMapper mapper, AccountLifecycleService lifecycle) {
        this.mapper = mapper;
        this.lifecycle = lifecycle;
    }

    @KafkaListener(
            id = "notification-account-deletion",
            topics = "${yeyamo.kafka.topics.user-events:user-events}",
            groupId = "${spring.kafka.consumer.group-id:notification-service}-account-deletion")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        String eventType = text(event, "eventType");
        if (eventType == null || !HANDLED.contains(eventType)) return;

        String userId = text(event.path("payload"), "authUserId");
        if (userId == null || userId.isBlank()) {
            log.warn("event=NOTIFICATION_ACCOUNT_DELETION_IGNORED eventType={} reason=NO_AUTH_USER_ID", eventType);
            return;
        }

        switch (eventType) {
            case DELETION_REQUESTED -> lifecycle.revokePushTokens(userId);
            case DELETION_CANCELLED -> lifecycle.cancelDeletion(userId);
            case DELETED -> lifecycle.erase(userId);
            default -> throw new IllegalStateException("Unreachable event type: " + eventType);
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
