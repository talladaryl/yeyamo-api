package com.yeyamo_mobile.api.catalog_service.partner;

import java.time.Instant;
import java.util.UUID;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Tient a jour la projection locale depuis {@code partner.status_changed}.
 *
 * <p>Groupe de consommateurs dedie : la projection ne doit pas partager son curseur
 * avec les autres consommateurs du service.</p>
 */
@Component
public class PartnerStatusConsumer {
    private final ObjectMapper mapper;
    private final PartnerStatusProjectionRepository partners;

    public PartnerStatusConsumer(ObjectMapper mapper, PartnerStatusProjectionRepository partners) {
        this.mapper = mapper;
        this.partners = partners;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.partner-events:partner-events}",
            groupId = "${spring.kafka.consumer.group-id:catalog-service}-partner-status")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        if (!"partner.status_changed".equals(text(event, "eventType"))) {
            return;
        }
        JsonNode payload = event.path("payload");
        String rawPartnerId = text(payload, "partnerId");
        String owner = text(payload, "ownerUserId");
        String status = text(payload, "status");
        if (rawPartnerId == null || owner == null || status == null) {
            return;
        }
        Instant occurredAt = instant(text(payload, "occurredAt"), text(event, "occurredAt"));
        if (occurredAt == null) {
            return;
        }
        UUID partnerId = UUID.fromString(rawPartnerId);
        PartnerStatusProjection projection = partners.findById(partnerId).orElse(null);
        if (projection == null) {
            partners.save(new PartnerStatusProjection(partnerId, owner, status, occurredAt));
            return;
        }
        // Un evenement plus ancien, ou rejoue, ne doit pas revenir en arriere.
        if (!projection.accepts(occurredAt)) {
            return;
        }
        projection.apply(owner, status, occurredAt);
        partners.save(projection);
    }

    private Instant instant(String first, String fallback) {
        for (String value : new String[] { first, fallback }) {
            if (value == null) continue;
            try {
                return Instant.parse(value);
            } catch (RuntimeException ignored) {
                // Valeur illisible : on essaie la suivante.
            }
        }
        return null;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
