package com.yeyamo_mobile.api.user_service.infrastructure.messaging;

import java.util.UUID;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.user_service.application.UserProfileService;
import com.yeyamo_mobile.api.user_service.domain.model.DisplayNames;

@Component
public class UserCreatedEventConsumer {
    private final ObjectMapper objectMapper;
    private final UserProfileService profileService;
    private final ProcessedEventRepository processedEvents;

    public UserCreatedEventConsumer(ObjectMapper objectMapper, UserProfileService profileService,
            ProcessedEventRepository processedEvents) {
        this.objectMapper = objectMapper;
        this.profileService = profileService;
        this.processedEvents = processedEvents;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.user-events:user-events}",
            groupId = "${spring.kafka.consumer.group-id:user-service}")
    @Transactional
    public void consume(String rawEvent) throws Exception {
        JsonNode event = objectMapper.readTree(rawEvent);
        String eventType = text(event, "eventType");
        /*
         * T2-A 1.4. Deux types, un seul traitement.
         *
         * <p>`user.identity_backfill` porte exactement la meme identite que
         * `user.created`, rejouee une fois par auth-service pour les comptes dont
         * l'evenement d'origine s'etait perdu. Le traitement est identique parce
         * que `createFromIdentityWithLocation` est deja idempotent : il cree le
         * profil s'il manque, complete les seuls champs vides, et ne touche a
         * rien d'autre.</p>
         */
        if (!"user.created".equals(eventType) && !"user.identity_backfill".equals(eventType)) return;
        UUID eventId = UUID.fromString(required(event, "eventId"));
        if (processedEvents.existsById(eventId)) return;

        JsonNode payload = event.path("payload");
        String authUserId = first(payload, "userId", "id", "authUserId");
        // « email » a ete retire de cette liste : un profil ne porte jamais
        // l'adresse de son titulaire comme nom. Un nom invalide ou absent
        // devient le libelle neutre de DisplayNames, jamais une erreur : refuser
        // l'evenement laisserait le compte sans profil.
        String displayName = DisplayNames.sanitizeOrFallback(firstOptional(payload, "displayName", "name"));
        
        // Get geographic data from auth-service event
        String countryCode = text(payload, "countryCode");
        String cityIdStr = text(payload, "cityId");
        String preferredLanguageCode = text(payload, "preferredLanguageCode");
        String timezone = text(payload, "timezone");
        
        UUID cityId = null;
        if (cityIdStr != null && !cityIdStr.isBlank()) {
            try {
                cityId = UUID.fromString(cityIdStr);
            } catch (IllegalArgumentException ignored) {
                // Log and continue without cityId
            }
        }
        
        // Create profile with geographic data
        profileService.createFromIdentityWithLocation(authUserId, displayName, countryCode,
                cityId, preferredLanguageCode, timezone, text(event, "correlationId"));
        processedEvents.save(new ProcessedEventEntity(eventId, eventType));
    }

    private String required(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
        return value;
    }
    private String first(JsonNode node, String... fields) {
        String value = firstOptional(node, fields);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("User identity is required");
        return value;
    }
    private String firstOptional(JsonNode node, String... fields) {
        for (String field : fields) { String value = text(node, field); if (value != null && !value.isBlank()) return value; }
        return null;
    }
    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
