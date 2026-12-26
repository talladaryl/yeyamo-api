package com.yeyamo_mobile.api.catalog_service.infrastructure.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.catalog_service.application.CatalogAssetService;
import com.yeyamo_mobile.api.catalog_service.application.port.CatalogOutboxPort;
import com.yeyamo_mobile.api.catalog_service.domain.model.AssetStatus;
import com.yeyamo_mobile.api.catalog_service.domain.model.AssetType;
import com.yeyamo_mobile.api.catalog_service.domain.model.CatalogAsset;
import com.yeyamo_mobile.api.catalog_service.domain.port.CatalogAssetRepository;

/**
 * H2 1.1 - La publication d'un etablissement traverse bien le catalogue.
 *
 * <p><strong>Ce qu'on a constate en production.</strong> Cinq lieux
 * {@code PUBLISHED} dans place-service ; dans catalog-service, trois
 * {@code PUBLISHED} et deux {@code DRAFT}. {@code catalog_processed_events} ne
 * contenait que cinq {@code place.created} : aucun {@code place.updated} n'avait
 * jamais ete consomme, donc le passage a publie des deux retardataires n'etait
 * jamais arrive jusqu'ici.</p>
 *
 * <p>Ce test verifie les deux moities de la chaine : un {@code place.updated}
 * portant {@code PUBLISHED} donne bien un actif {@code PUBLISHED}, et il depose
 * un {@code catalog.asset.synchronized} -- l'evenement dont discovery-service se
 * sert pour indexer. Sans ce second point, l'actif serait juste, et Explorer
 * resterait vide.</p>
 */
class PlacePublicationReachesCatalogTest {

    private static final String PLACE_ID = "11111111-1111-4111-8111-111111111111";
    private static final UUID PARTNER = UUID.fromString("d37633a9-3547-461a-9c93-b40b49f0649c");

    private final MemoryAssets assets = new MemoryAssets();
    private final RecordingOutbox outbox = new RecordingOutbox();
    private final MemoryProcessed processed = new MemoryProcessed();
    private final LegacyPlaceEventConsumer consumer = new LegacyPlaceEventConsumer(
            new ObjectMapper(), new CatalogAssetService(assets, outbox), processed);

    @Test
    @DisplayName("place.updated PUBLISHED rend l'actif publie et emet l'evenement d'indexation")
    void anUpdateToPublishedSynchronisesTheAssetAndEmitsTheIndexingEvent() throws Exception {
        consumer.consume(event("place.updated", "PUBLISHED"));

        CatalogAsset asset = assets.findBySourceAndExternalId("place-service", PLACE_ID).orElse(null);
        assertNotNull(asset, "l'actif doit exister");
        assertEquals(AssetStatus.PUBLISHED, asset.getStatus());
        assertTrue(outbox.events.contains("catalog.asset.synchronized"),
                "sans cet evenement, discovery-service n'indexe rien : " + outbox.events);
    }

    /**
     * Le defaut exact de production : cree en brouillon, publie ensuite.
     *
     * <p>C'est la sequence des deux etablissements restes {@code DRAFT} dans le
     * catalogue. Le second message doit corriger le premier.</p>
     */
    @Test
    @DisplayName("cree en brouillon puis publie : le second message corrige le premier")
    void anUpdateAfterADraftCreationFixesTheStatus() throws Exception {
        consumer.consume(event("place.created", "DRAFT"));
        assertEquals(AssetStatus.DRAFT,
                assets.findBySourceAndExternalId("place-service", PLACE_ID).orElseThrow().getStatus());

        consumer.consume(event("place.updated", "PUBLISHED"));

        assertEquals(AssetStatus.PUBLISHED,
                assets.findBySourceAndExternalId("place-service", PLACE_ID).orElseThrow().getStatus(),
                "le passage a publie doit etre recopie");
        assertEquals(1, assets.stored.size(), "aucun doublon : la cle est (source, externalId)");
    }

    /** Rejoue, le meme message ne refait rien : la reception est marquee. */
    @Test
    @DisplayName("un message rejoue n'est pas retraite")
    void aReplayedMessageIsNotProcessedTwice() throws Exception {
        String raw = event("place.updated", "PUBLISHED");

        consumer.consume(raw);
        int afterFirst = outbox.events.size();
        consumer.consume(raw);

        assertEquals(afterFirst, outbox.events.size(), "le second passage ne doit rien emettre");
    }

    /** Une suggestion n'est pas un etablissement : elle n'entre pas au catalogue. */
    @Test
    @DisplayName("place.suggestion.* n'est jamais projete comme un etablissement")
    void aSuggestionIsNeverProjectedAsAPlace() throws Exception {
        consumer.consume(event("place.suggestion.created", "PENDING"));

        assertTrue(assets.stored.isEmpty(), "une suggestion attend une decision humaine");
    }

    /** L'enveloppe d'un evenement place, telle que place-service l'ecrit. */
    private String event(String eventType, String status) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("placeId", PLACE_ID);
        payload.put("partnerId", PARTNER.toString());
        payload.put("name", "Hotel Mont Febe");
        payload.put("slug", "hotel-mont-febe");
        payload.put("category", "hotel");
        payload.put("countryCode", "CM");
        payload.put("regionCode", "02");
        payload.put("latitude", 3.8765);
        payload.put("longitude", 11.4982);
        payload.put("status", status);

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", UUID.nameUUIDFromBytes((eventType + status).getBytes()).toString());
        envelope.put("eventType", eventType);
        envelope.put("eventVersion", 2);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("producer", "place-service");
        envelope.put("aggregateType", "place");
        envelope.put("aggregateId", PLACE_ID);
        envelope.put("correlationId", UUID.randomUUID().toString());
        envelope.put("payload", payload);
        return new ObjectMapper().writeValueAsString(envelope);
    }

    // ---- doublures ------------------------------------------------------

    private static class MemoryAssets implements CatalogAssetRepository {
        final Map<String, CatalogAsset> stored = new LinkedHashMap<>();

        @Override
        public CatalogAsset save(CatalogAsset asset) {
            stored.put(asset.getSource() + "/" + asset.getExternalId(), asset);
            return asset;
        }

        @Override
        public Optional<CatalogAsset> findBySourceAndExternalId(String source, String externalId) {
            return Optional.ofNullable(stored.get(source + "/" + externalId));
        }

        @Override public Optional<CatalogAsset> findById(UUID id) { return Optional.empty(); }
        @Override public boolean existsById(UUID id) { return false; }
        @Override public List<CatalogAsset> findAllById(List<UUID> ids) { return List.of(); }
        @Override public Optional<CatalogAsset> findBySlug(String slug) { return Optional.empty(); }
        @Override public boolean existsBySlugAndIdNot(String slug, UUID id) { return false; }
        @Override public List<CatalogAsset> search(AssetStatus status, AssetType type, String regionCode,
                String categoryCode, String query, int limit) { return List.of(); }
        @Override public List<CatalogAsset> findNearby(double latitude, double longitude, double radiusMeters,
                AssetType type, String categoryCode, int limit) { return List.of(); }
    }

    private static class RecordingOutbox implements CatalogOutboxPort {
        final List<String> events = new ArrayList<>();

        @Override
        public void append(String eventType, CatalogAsset asset, String correlationId, String actorId) {
            events.add(eventType);
        }
    }

    private static class MemoryProcessed implements ProcessedEventRepository {
        final Map<UUID, ProcessedEventEntity> stored = new LinkedHashMap<>();

        @Override public <S extends ProcessedEventEntity> S save(S entity) {
            stored.put(entity.getEventId(), entity); return entity; }
        @Override public boolean existsById(UUID id) { return stored.containsKey(id); }
        @Override public Optional<ProcessedEventEntity> findById(UUID id) {
            return Optional.ofNullable(stored.get(id)); }
        @Override public List<ProcessedEventEntity> findAll() { return List.copyOf(stored.values()); }
        @Override public List<ProcessedEventEntity> findAll(org.springframework.data.domain.Sort sort) { return findAll(); }
        @Override public org.springframework.data.domain.Page<ProcessedEventEntity> findAll(org.springframework.data.domain.Pageable pageable) { throw new UnsupportedOperationException(); }
        @Override public List<ProcessedEventEntity> findAllById(Iterable<UUID> ids) { throw new UnsupportedOperationException(); }
        @Override public <S extends ProcessedEventEntity> List<S> saveAll(Iterable<S> entities) { entities.forEach(this::save); return List.of(); }
        @Override public long count() { return stored.size(); }
        @Override public void deleteById(UUID id) { stored.remove(id); }
        @Override public void delete(ProcessedEventEntity entity) { stored.remove(entity.getEventId()); }
        @Override public void deleteAllById(Iterable<? extends UUID> ids) { ids.forEach(stored::remove); }
        @Override public void deleteAll(Iterable<? extends ProcessedEventEntity> entities) { entities.forEach(this::delete); }
        @Override public void deleteAll() { stored.clear(); }
        @Override public void flush() { }
        @Override public <S extends ProcessedEventEntity> S saveAndFlush(S entity) { return save(entity); }
        @Override public <S extends ProcessedEventEntity> List<S> saveAllAndFlush(Iterable<S> entities) { return saveAll(entities); }
        @Override public void deleteAllInBatch(Iterable<ProcessedEventEntity> entities) { deleteAll(entities); }
        @Override public void deleteAllByIdInBatch(Iterable<UUID> ids) { deleteAllById(ids); }
        @Override public void deleteAllInBatch() { deleteAll(); }
        @Override public ProcessedEventEntity getOne(UUID id) { throw new UnsupportedOperationException(); }
        @Override public ProcessedEventEntity getById(UUID id) { throw new UnsupportedOperationException(); }
        @Override public ProcessedEventEntity getReferenceById(UUID id) { throw new UnsupportedOperationException(); }
        @Override public <S extends ProcessedEventEntity> Optional<S> findOne(org.springframework.data.domain.Example<S> example) { throw new UnsupportedOperationException(); }
        @Override public <S extends ProcessedEventEntity> List<S> findAll(org.springframework.data.domain.Example<S> example) { throw new UnsupportedOperationException(); }
        @Override public <S extends ProcessedEventEntity> List<S> findAll(org.springframework.data.domain.Example<S> example, org.springframework.data.domain.Sort sort) { throw new UnsupportedOperationException(); }
        @Override public <S extends ProcessedEventEntity> org.springframework.data.domain.Page<S> findAll(org.springframework.data.domain.Example<S> example, org.springframework.data.domain.Pageable pageable) { throw new UnsupportedOperationException(); }
        @Override public <S extends ProcessedEventEntity> long count(org.springframework.data.domain.Example<S> example) { throw new UnsupportedOperationException(); }
        @Override public <S extends ProcessedEventEntity> boolean exists(org.springframework.data.domain.Example<S> example) { throw new UnsupportedOperationException(); }
        @Override public <S extends ProcessedEventEntity, R> R findBy(org.springframework.data.domain.Example<S> example, java.util.function.Function<org.springframework.data.repository.query.FluentQuery.FetchableFluentQuery<S>, R> queryFunction) { throw new UnsupportedOperationException(); }
    }
}
