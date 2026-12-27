package com.yeyamo_mobile.api.catalog_service.infrastructure.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.yeyamo_mobile.api.catalog_service.application.CatalogAssetService;
import com.yeyamo_mobile.api.catalog_service.domain.model.AssetStatus;
import com.yeyamo_mobile.api.catalog_service.domain.model.AssetType;
import com.yeyamo_mobile.api.catalog_service.domain.model.CatalogAsset;
import com.yeyamo_mobile.api.catalog_service.domain.port.CatalogAssetRepository;
import com.yeyamo_mobile.api.catalog_service.infrastructure.outbox.CatalogOutboxEventEntity;
import com.yeyamo_mobile.api.catalog_service.infrastructure.outbox.CatalogOutboxEventRepository;
import com.yeyamo_mobile.api.catalog_service.infrastructure.outbox.JpaCatalogOutboxAdapter;

/**
 * P2 d - La couverture d'un lieu traverse la chaine jusqu'a l'index d'Explorer.
 *
 * <p><strong>Le maillon qui manquait.</strong> La galerie d'un lieu vivait dans
 * {@code place_media} et n'allait NULLE PART :
 * {@code PlaceEventPayload} ne portait aucune image,
 * {@code LegacyPlaceEventConsumer} n'avait donc rien a transmettre, et
 * {@code synchronizeExternalAsset} n'ecrivait jamais {@code catalog_asset_media}
 * pour un actif de source {@code place-service}. En bout de chaine,
 * {@code discovery_documents.cover_media_id} restait nul pour les sept lieux : les
 * cartes d'Explorer n'ont jamais eu d'image, quelle que soit la galerie du
 * lieu.</p>
 *
 * <p>Ce test parcourt les deux maillons que porte catalog-service : un
 * {@code place.updated} avec sa galerie donne un actif dont les medias sont ceux
 * du lieu, ET un {@code catalog.asset.synchronized} dont la charge utile porte
 * {@code coverMediaId}. Le dernier maillon -- la recopie dans le document de
 * decouverte -- est couvert par
 * {@code CatalogSyncCarriesCountryAndPositionTest}, cote discovery.</p>
 */
class PlaceCoverReachesDiscoveryTest {

    private static final String PLACE_ID = "30603b89-cb92-4ad2-9586-fdca14e4ed0b";
    private static final UUID PARTNER = UUID.fromString("d37633a9-3547-461a-9c93-b40b49f0649c");
    private static final UUID COVER = UUID.fromString("7b4f5c0e-1d2a-4b3c-8d9e-0f1a2b3c4d5e");
    private static final UUID SECOND = UUID.fromString("9c1d2e3f-4a5b-4c6d-8e9f-0a1b2c3d4e5f");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final MemoryAssets assets = new MemoryAssets();
    private final CatalogOutboxEventRepository outboxRepository = mock(CatalogOutboxEventRepository.class);
    private final JpaCatalogOutboxAdapter outbox = new JpaCatalogOutboxAdapter(outboxRepository, mapper);
    private final MemoryProcessed processed = new MemoryProcessed();
    private final LegacyPlaceEventConsumer consumer = new LegacyPlaceEventConsumer(
            mapper, new CatalogAssetService(assets, outbox), processed);

    @Test
    @DisplayName("la galerie du lieu devient celle de l'actif")
    void theGalleryOfThePlaceBecomesTheGalleryOfTheAsset() throws Exception {
        consumer.consume(event(List.of(COVER.toString(), SECOND.toString())));

        CatalogAsset asset = assets.stored.values().iterator().next();
        assertEquals(List.of(COVER, SECOND), asset.getMediaIds(),
                "sans cela, catalog_asset_media reste vide pour tout lieu");
    }

    @Test
    @DisplayName("la charge utile de synchronisation porte la couverture")
    void thesynchronisationPayloadCarriesTheCover() throws Exception {
        consumer.consume(event(List.of(COVER.toString(), SECOND.toString())));

        JsonNode payload = lastPayload();
        assertEquals(COVER.toString(), payload.path("coverMediaId").asText(null),
                "c'est ce champ que DiscoveryEventConsumer recopie dans cover_media_id");
        assertEquals(2, payload.path("mediaIds").size());
    }

    /** L'ordre fait la couverture : la premiere photo du lieu gagne. */
    @Test
    @DisplayName("la couverture est la PREMIERE photo, pas une au hasard")
    void thecoverIsTheFirstPhoto() throws Exception {
        consumer.consume(event(List.of(SECOND.toString(), COVER.toString())));

        assertEquals(SECOND.toString(), lastPayload().path("coverMediaId").asText(null));
    }

    /** Un lieu sans photo ne fabrique pas de couverture. */
    @Test
    @DisplayName("sans photo, la couverture reste nulle")
    void withoutAPhotoTheCoverStaysNull() throws Exception {
        consumer.consume(event(List.of()));

        assertTrue(lastPayload().path("coverMediaId").isNull(),
                "le repli par categorie se decide cote application");
    }

    /**
     * Une charge utile SANS le champ ne vide pas la galerie.
     *
     * <p>Un evenement ancien, ou un producteur qui ne l'envoie pas encore, ne doit
     * pas effacer ce qu'une synchronisation precedente a depose. C'est la
     * difference entre « absent » et « vide ».</p>
     */
    @Test
    @DisplayName("une charge utile sans galerie ne l'efface pas")
    void apayloadWithoutAGalleryDoesNotEraseIt() throws Exception {
        consumer.consume(event(List.of(COVER.toString())));
        assertEquals(List.of(COVER), assets.stored.values().iterator().next().getMediaIds());

        consumer.consume(eventWithoutMedia());

        assertEquals(List.of(COVER), assets.stored.values().iterator().next().getMediaIds(),
                "absent n'est pas vide");
    }

    // ---- outillage ------------------------------------------------------

    private JsonNode lastPayload() throws Exception {
        ArgumentCaptor<CatalogOutboxEventEntity> saved = ArgumentCaptor.forClass(CatalogOutboxEventEntity.class);
        verify(outboxRepository, org.mockito.Mockito.atLeastOnce()).save(saved.capture());
        JsonNode envelope = mapper.readTree(saved.getValue().getPayload());
        JsonNode payload = envelope.get("payload");
        assertNotNull(payload);
        return payload;
    }

    private String event(List<String> mediaIds) throws Exception {
        Map<String, Object> payload = basePayload();
        payload.put("mediaIds", mediaIds);
        payload.put("coverMediaId", mediaIds.isEmpty() ? null : mediaIds.get(0));
        return envelope(payload, "with-media-" + mediaIds);
    }

    private String eventWithoutMedia() throws Exception {
        return envelope(basePayload(), "without-media");
    }

    private Map<String, Object> basePayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("placeId", PLACE_ID);
        payload.put("partnerId", PARTNER.toString());
        payload.put("name", "Hotel Mont Febe");
        payload.put("slug", "hotel-mont-febe");
        payload.put("category", "hotel");
        payload.put("countryCode", "CM");
        payload.put("regionCode", "02");
        payload.put("city", "Yaounde 2");
        payload.put("latitude", 3.8765);
        payload.put("longitude", 11.4982);
        payload.put("status", "PUBLISHED");
        return payload;
    }

    private String envelope(Map<String, Object> payload, String seed) throws Exception {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", UUID.nameUUIDFromBytes(seed.getBytes()).toString());
        envelope.put("eventType", "place.updated");
        envelope.put("eventVersion", 2);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("producer", "place-service");
        envelope.put("aggregateType", "place");
        envelope.put("aggregateId", PLACE_ID);
        envelope.put("correlationId", UUID.randomUUID().toString());
        envelope.put("payload", payload);
        return mapper.writeValueAsString(envelope);
    }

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

    /** La reception, en memoire : seul {@code existsById} et {@code save} servent. */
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
