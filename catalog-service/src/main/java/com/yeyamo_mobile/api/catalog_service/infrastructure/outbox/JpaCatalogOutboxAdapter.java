package com.yeyamo_mobile.api.catalog_service.infrastructure.outbox;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.catalog_service.application.port.CatalogOutboxPort;
import com.yeyamo_mobile.api.catalog_service.application.port.OutboxPort;
import com.yeyamo_mobile.api.catalog_service.domain.model.CatalogAsset;

@Component
public class JpaCatalogOutboxAdapter implements OutboxPort, CatalogOutboxPort {
    private final CatalogOutboxEventRepository repository;
    private final ObjectMapper objectMapper;

    public JpaCatalogOutboxAdapter(CatalogOutboxEventRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Override
    public void append(String eventType, String aggregateId, String actorId, String correlationId,
            Map<String, String> payload) {
        appendEnvelope(eventType, "CatalogCollection", aggregateId, actorId, correlationId, payload);
    }

    /**
     * La charge utile d'un evenement d'ACTIF, telle que discovery-service la lit.
     *
     * <p><strong>P1 a. Ce qui manquait.</strong> Cette charge utile ne portait ni
     * {@code latitude} ni {@code longitude}. {@code DiscoveryEventConsumer:39} les
     * lit pourtant ({@code number(p,"latitude")}) et obtenait donc toujours
     * {@code null} ; la colonne {@code location} de {@code discovery_documents}
     * est CALCULEE a partir de ces deux-la ({@code V1__discovery_schema.sql:14}),
     * elle restait donc nulle elle aussi. Or {@code searchGeo} exige
     * {@code d.location is not null} ({@code SpringDiscoveryDocumentRepository:87})
     * : « Pres de vous » ne pouvait rendre aucun lieu, alors que
     * {@code catalog_assets} porte bien les coordonnees des sept lieux.</p>
     *
     * <p><strong>Et la couverture.</strong> {@code coverMediaId} manquait aussi,
     * alors que le consommateur le lit depuis 3b.2
     * ({@code DiscoveryEventConsumer:52}) : la colonne {@code cover_media_id} de
     * la migration V5 ne pouvait donc jamais se remplir, et les cartes d'Explorer
     * n'avaient jamais d'image. C'est le premier media de l'actif -- la
     * couverture, par convention de {@code place-service}, qui range sa galerie
     * par {@code display_order}.</p>
     *
     * <p>{@code getMediaIds()} lit une {@code @ElementCollection}, donc LAZY :
     * cette methode n'est appelee que depuis {@code CatalogAssetService}, annote
     * {@code @Transactional} au niveau de la classe, donc la session est ouverte.
     * C'est la meme regle que celle rappelee par l'incident du 27/12.</p>
     */
    @Override
    public void append(String eventType, CatalogAsset asset, String correlationId, String actorId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("assetId", asset.getId());
        payload.put("type", asset.getType());
        payload.put("ownerId", asset.getOwnerId());
        payload.put("source", asset.getSource());
        payload.put("externalId", asset.getExternalId());
        payload.put("name", asset.getName());
        payload.put("slug", asset.getSlug());
        /*
         * P1 3. La description, qui nourrit la recherche plein texte.
         *
         * <p>{@code discovery_documents.search_vector} est calculee sur
         * {@code title || description || city} ({@code V1__discovery_schema.sql:18}).
         * Faute de description dans cette charge utile, la colonne restait nulle
         * pour tout lieu, et la recherche ne retrouvait un lieu que par son titre
         * ou sa ville.</p>
         */
        payload.put("description", asset.getDescription());
        payload.put("categoryCode", asset.getCategoryCode());
        payload.put("countryCode", asset.getCountryCode());
        payload.put("regionCode", asset.getRegionCode());
        payload.put("city", asset.getCity());
        payload.put("address", asset.getAddress());
        // P1 a. La position, sans laquelle « Pres de vous » ne peut rien rendre.
        payload.put("latitude", asset.getLocation() == null ? null : asset.getLocation().latitude());
        payload.put("longitude", asset.getLocation() == null ? null : asset.getLocation().longitude());
        List<UUID> mediaIds = asset.getMediaIds();
        payload.put("mediaIds", mediaIds);
        // P2 d. La couverture : le premier media, jamais une URL.
        payload.put("coverMediaId", mediaIds.isEmpty() ? null : mediaIds.get(0));
        payload.put("price", asset.getPrice());
        payload.put("currency", asset.getCurrency());
        payload.put("durationMinutes", asset.getDurationMinutes());
        payload.put("status", asset.getStatus());
        appendEnvelope(eventType, "CatalogAsset", asset.getId().toString(), actorId, correlationId, payload);
    }

    private void appendEnvelope(String eventType, String aggregateType, String aggregateId, String actorId,
            String correlationId, Map<String, ?> payload) {
        UUID eventId = UUID.randomUUID();
        Instant occurredAt = Instant.now();
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId);
        envelope.put("eventType", eventType);
        envelope.put("eventVersion", 1);
        envelope.put("occurredAt", occurredAt);
        envelope.put("producer", "catalog-service");
        envelope.put("correlationId", correlationId);
        envelope.put("actorId", actorId);
        envelope.put("payload", payload);
        try {
            CatalogOutboxEventEntity event = new CatalogOutboxEventEntity();
            event.setId(eventId); 
            event.setAggregateType(aggregateType);
            event.setAggregateId(aggregateId);
            event.setEventType(eventType); 
            event.setPayload(objectMapper.writeValueAsString(envelope));
            event.setOccurredAt(occurredAt);
            repository.save(event);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize catalog domain event", exception);
        }
    }
}
