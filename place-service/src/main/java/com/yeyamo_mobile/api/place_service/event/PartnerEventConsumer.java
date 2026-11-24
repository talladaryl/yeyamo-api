package com.yeyamo_mobile.api.place_service.event;

import java.time.Instant;
import java.util.UUID;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.place_service.models.PartnerReadModel;
import com.yeyamo_mobile.api.place_service.repository.PartnerReadModelRepository;

@Component
public class PartnerEventConsumer {
    private final ObjectMapper mapper; private final PartnerReadModelRepository partners;
    public PartnerEventConsumer(ObjectMapper mapper, PartnerReadModelRepository partners) { this.mapper=mapper; this.partners=partners; }
    @KafkaListener(topics="${yeyamo.kafka.topics.partner-events:partner-events}", groupId="${spring.kafka.consumer.group-id:place-service}")
    @Transactional public void consume(String raw) throws Exception {
        JsonNode event=mapper.readTree(raw); String type=text(event,"eventType"); if(type==null||!type.startsWith("partner.")) return;
        JsonNode payload=event.path("payload"); String rawPartnerId=text(payload,"partnerId"); String owner=text(payload,"ownerUserId"); String status=text(payload,"status");
        if(rawPartnerId==null||owner==null||status==null) return;
        Instant occurredAt=instant(text(payload,"occurredAt"),text(event,"occurredAt"));
        if(occurredAt==null) return;
        UUID partnerId=UUID.fromString(rawPartnerId);
        PartnerReadModel partner=partners.findById(partnerId).orElse(null);
        if(partner==null){ partners.save(new PartnerReadModel(partnerId,owner,status,occurredAt)); return; }
        // Garde d'ordre : un evenement plus ancien, ou rejoue, ne doit pas revenir en arriere.
        if(!occurredAt.isAfter(partner.getUpdatedAt())) return;
        partner.setOwnerUserId(owner); partner.setStatus(status); partner.setUpdatedAt(occurredAt); partners.save(partner);
    }
    private Instant instant(String first,String fallback){
        for(String value:new String[]{first,fallback}){
            if(value==null) continue;
            try { return Instant.parse(value); } catch(RuntimeException ignored) { /* on essaie la suivante */ }
        }
        return null;
    }
    private String text(JsonNode node,String field){JsonNode value=node.get(field);return value==null||value.isNull()?null:value.asText();}
}
