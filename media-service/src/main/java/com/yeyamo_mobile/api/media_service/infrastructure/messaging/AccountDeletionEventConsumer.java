package com.yeyamo_mobile.api.media_service.infrastructure.messaging;

import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.media_service.application.AccountLifecycleService;

/**
 * {@code user.deleted}, cote medias.
 *
 * <p>Les deux autres evenements du cycle ne sont pas traites, et ce n'est pas
 * un oubli : un media n'est jamais lu seul, toujours a travers une publication,
 * un commentaire ou un profil, et ce sont eux qui sont masques pendant le delai
 * de grace. Voir {@link AccountLifecycleService}.</p>
 *
 * <p><strong>Rejouable</strong> : un media deja supprime n'est plus candidat,
 * donc un second passage ne fait rien.</p>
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
            id = "media-account-deletion",
            topics = "${yeyamo.kafka.topics.user-events:user-events}",
            groupId = "${spring.kafka.consumer.group-id:media-service}-account-deletion")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        String eventType = text(event, "eventType");
        if (eventType == null || !HANDLED.contains(eventType)) return;

        String ownerId = text(event.path("payload"), "authUserId");
        if (ownerId == null || ownerId.isBlank()) {
            log.warn("event=MEDIA_ACCOUNT_DELETION_IGNORED reason=NO_AUTH_USER_ID");
            return;
        }

        log.info("event=MEDIA_ACCOUNT_ERASE_APPLIED ownerId={} media={}", ownerId, lifecycle.erase(ownerId));
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
