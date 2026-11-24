package com.yeyamo_mobile.api.ads_delivery_service.infrastructure.messaging;

import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.ads_delivery_service.application.AccountLifecycleService;

/**
 * {@code user.deleted}, cote ads-delivery-service.
 *
 * <p>Les deux autres evenements du cycle ne sont pas traites, et ce n'est pas un
 * oubli : une diffusion publicitaire n'est jamais montree a un tiers, il n'y a donc
 * rien a masquer. Seul l'effacement definitif agit donc ici.</p>
 *
 * <p><strong>Rejouable</strong> : l'operation est idempotente, et un second
 * passage ne trouve plus rien a faire. Aucune garde d'ordre n'est necessaire --
 * il n'y a pas d'etat a inverser, seulement un effacement final.</p>
 */
@Component
public class AccountDeletionEventConsumer {
    private static final Logger log = LoggerFactory.getLogger(AccountDeletionEventConsumer.class);
    private static final Set<String> HANDLED = Set.of("user.deleted");

    private final ObjectMapper mapper;
    private final AccountLifecycleService lifecycle;

    public AccountDeletionEventConsumer(ObjectMapper mapper, AccountLifecycleService lifecycle) {
        this.mapper = mapper;
        this.lifecycle = lifecycle;
    }

    @KafkaListener(
            id = "ads-account-deletion",
            topics = "${yeyamo.kafka.topics.user-events:user-events}",
            groupId = "${spring.kafka.consumer.group-id:ads-delivery-service}-account-deletion")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        String eventType = text(event, "eventType");
        if (eventType == null || !HANDLED.contains(eventType)) return;

        String userId = text(event.path("payload"), "authUserId");
        if (userId == null || userId.isBlank()) {
            log.warn("event={}_ACCOUNT_DELETION_IGNORED reason=NO_AUTH_USER_ID", "ADS");
            return;
        }

        log.info("event=ADS_ACCOUNT_ERASE_APPLIED affected={}", lifecycle.erase(userId));
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
