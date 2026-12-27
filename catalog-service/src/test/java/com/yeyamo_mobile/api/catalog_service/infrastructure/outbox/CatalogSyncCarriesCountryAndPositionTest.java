package com.yeyamo_mobile.api.catalog_service.infrastructure.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.catalog_service.domain.model.AssetType;
import com.yeyamo_mobile.api.catalog_service.domain.model.CatalogAsset;
import com.yeyamo_mobile.api.catalog_service.domain.model.GeoPoint;

/**
 * P1 a - La charge utile du catalogue porte le pays ET la position.
 *
 * <p><strong>Ce qu'on a mesure en production (27/12, 12:24).</strong> Les sept
 * documents PLACE de {@code yeyamo_discovery} avaient {@code country_code} VIDE et
 * {@code location} NULLE, alors que {@code yeyamo_catalog.catalog_assets} portait
 * {@code country_code = 'CM'} et des coordonnees pour chacun. Explorer filtre sur
 * le pays et « Pres de vous » exige une position : l'onglet entier etait vide.</p>
 *
 * <p><strong>La cause, ici.</strong> {@code JpaCatalogOutboxAdapter.append} ne
 * mettait NI {@code latitude} NI {@code longitude} dans la charge utile de
 * {@code catalog.asset.synchronized}. {@code DiscoveryEventConsumer:39} les lit
 * pourtant, et obtenait donc {@code null} ; la colonne {@code location} de
 * {@code discovery_documents} etant CALCULEE a partir de ces deux-la
 * ({@code V1__discovery_schema.sql:14}), elle restait nulle. La couverture
 * ({@code coverMediaId}) manquait de la meme facon depuis 3b.2.</p>
 *
 * <p>Ce test lit la charge utile REELLE -- celle que l'adaptateur serialise -- et
 * non une charge utile reecrite pour l'occasion : c'est le seul moyen de prendre
 * un champ absent.</p>
 */
class CatalogSyncCarriesCountryAndPositionTest {

    private static final UUID OWNER = UUID.fromString("d37633a9-3547-461a-9c93-b40b49f0649c");
    private static final String EXTERNAL_ID = "30603b89-cb92-4ad2-9586-fdca14e4ed0b";
    /** Les coordonnees reelles de l'Hotel Mont Febe, a Yaounde. */
    private static final double LATITUDE = 3.8765;
    private static final double LONGITUDE = 11.4982;

    private final CatalogOutboxEventRepository repository = mock(CatalogOutboxEventRepository.class);
    /* Le meme reglage que celui de Spring Boot : JSR-310 enregistre, dates en ISO. */
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules()
            .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final JpaCatalogOutboxAdapter adapter = new JpaCatalogOutboxAdapter(repository, mapper);

    @Test
    @DisplayName("la charge utile porte latitude et longitude")
    void theSynchronisationCarriesThePosition() throws Exception {
        JsonNode payload = payloadOf(place());

        assertTrue(payload.has("latitude"),
                "sans latitude, la colonne calculee `location` de discovery reste nulle et "
                        + "`searchGeo` ecarte le document : " + payload);
        assertTrue(payload.has("longitude"), "longitude absente : " + payload);
        assertEquals(LATITUDE, payload.get("latitude").asDouble(), 0.000001);
        assertEquals(LONGITUDE, payload.get("longitude").asDouble(), 0.000001);
    }

    @Test
    @DisplayName("la charge utile porte le pays")
    void theSynchronisationCarriesTheCountry() throws Exception {
        JsonNode payload = payloadOf(place());

        assertEquals("CM", payload.path("countryCode").asText(null),
                "Explorer filtre sur le pays : sans lui, aucun document n'est rendu");
    }

    /**
     * La couverture : le PREMIER media, et jamais une URL (P2 d).
     *
     * <p>Une URL signee a une duree de vie ; la stocker en base la rendrait fausse
     * au bout de quelques heures. Seul l'identifiant traverse la chaine.</p>
     */
    @Test
    @DisplayName("la charge utile porte l'identifiant de la couverture")
    void theSynchronisationCarriesTheCoverIdentifier() throws Exception {
        UUID cover = UUID.randomUUID();
        CatalogAsset asset = place();
        asset.enrich(List.of(cover, UUID.randomUUID()), null, null, null, null, null, null, null, null, null);

        JsonNode payload = payloadOf(asset);

        assertEquals(cover.toString(), payload.path("coverMediaId").asText(null),
                "sans cet identifiant, `cover_media_id` de la migration V5 ne se remplit jamais");
        assertTrue(payload.path("coverMediaId").asText("").indexOf('/') < 0,
                "jamais une URL : seulement un identifiant");
    }

    /** Un actif sans media n'invente pas de couverture. */
    @Test
    @DisplayName("sans media, la couverture est nulle")
    void withoutMediaTheCoverStaysNull() throws Exception {
        JsonNode payload = payloadOf(place());

        assertTrue(payload.path("coverMediaId").isNull(),
                "le repli par categorie se decide cote application, pas ici");
    }

    // ---- outillage ------------------------------------------------------

    private CatalogAsset place() {
        return CatalogAsset.create(AssetType.PLACE, OWNER, "place-service", EXTERNAL_ID,
                "Hotel Mont Febe", "hotel-mont-febe", null, "hotel", "CM", "02",
                "Yaounde 2", null, null, new GeoPoint(LATITUDE, LONGITUDE));
    }

    private JsonNode payloadOf(CatalogAsset asset) throws Exception {
        adapter.append("catalog.asset.synchronized", asset, UUID.randomUUID().toString(), "place-service");

        ArgumentCaptor<CatalogOutboxEventEntity> saved = ArgumentCaptor.forClass(CatalogOutboxEventEntity.class);
        verify(repository).save(saved.capture());
        JsonNode envelope = mapper.readTree(saved.getValue().getPayload());
        JsonNode payload = envelope.get("payload");
        assertNotNull(payload, "l'enveloppe doit porter une charge utile");
        return payload;
    }
}
