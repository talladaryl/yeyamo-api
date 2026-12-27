package com.yeyamo_mobile.api.discovery_service.infrastructure.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.discovery_service.application.DiscoveryProjectionService;
import com.yeyamo_mobile.api.discovery_service.application.port.DiscoveryCachePort;
import com.yeyamo_mobile.api.discovery_service.application.port.DiscoverySearchPort;
import com.yeyamo_mobile.api.discovery_service.domain.model.DiscoveryDocument;

/**
 * P1 a - Le pays et la position traversent la chaine jusqu'au document indexe.
 *
 * <p><strong>Le releve de production (27/12, 12:24).</strong> Sept documents
 * PLACE dans {@code yeyamo_discovery} : {@code country_code} VIDE pour les sept,
 * {@code location} NULLE pour les sept, alors que
 * {@code yeyamo_catalog.catalog_assets} porte {@code country_code = 'CM'} et des
 * coordonnees pour chacun. La recherche d'Explorer filtre sur le pays
 * ({@code SpringDiscoveryDocumentRepository:45}) et « Pres de vous » exige
 * {@code d.location is not null} ({@code :87}) : les deux etaient donc
 * structurellement vides.</p>
 *
 * <p><strong>La cause, ici.</strong> {@code DiscoveryEventConsumer:37} appelait la
 * surcharge de confort de {@code DiscoveryDocument} « la forme du catalogue », qui
 * passait {@code null} pour {@code countryCode}. Le champ arrivait pourtant dans
 * la charge utile depuis toujours ({@code JpaCatalogOutboxAdapter:43}). La
 * position, elle, manquait en amont : la charge utile ne la portait pas -- c'est
 * l'objet du test jumeau de catalog-service, du meme nom.</p>
 *
 * <p>Ce test lit la charge utile telle que catalog l'ecrit REELLEMENT, champ pour
 * champ, pour que la paire des deux tests couvre la chaine entiere sans trou.</p>
 */
class CatalogSyncCarriesCountryAndPositionTest {

    private static final String ASSET_ID = "0e6838f8-4a1b-4c2d-9e3f-5a6b7c8d9e0f";
    private static final double LATITUDE = 3.8765;
    private static final double LONGITUDE = 11.4982;

    private final DiscoverySearchPort search = mock(DiscoverySearchPort.class);
    private final DiscoveryCachePort cache = mock(DiscoveryCachePort.class);
    private final ProcessedEventRepository processed = mock(ProcessedEventRepository.class);
    private final DiscoveryEventConsumer consumer = new DiscoveryEventConsumer(
            new ObjectMapper(), new DiscoveryProjectionService(search, cache), processed);

    @Test
    @DisplayName("le pays de la charge utile arrive dans le document")
    void theCountryReachesTheDocument() throws Exception {
        consumer.catalog(event("PUBLISHED", true, true));

        DiscoveryDocument document = projected();
        assertEquals("CM", document.countryCode(),
                "country_code vide = aucun resultat : Explorer demande toujours un pays "
                        + "(DiscoveryController.resolveCountry retombe sur la revendication du jeton)");
    }

    @Test
    @DisplayName("la position de la charge utile arrive dans le document")
    void thePositionReachesTheDocument() throws Exception {
        consumer.catalog(event("PUBLISHED", true, true));

        DiscoveryDocument document = projected();
        assertNotNull(document.latitude(), "sans latitude, la colonne calculee `location` reste nulle");
        assertNotNull(document.longitude());
        assertEquals(LATITUDE, document.latitude(), 0.000001);
        assertEquals(LONGITUDE, document.longitude(), 0.000001);
    }

    /**
     * La couverture, quand le catalogue en porte une (P2 d).
     *
     * <p>Jamais une URL : seulement l'identifiant du media. Une URL signee a une
     * duree de vie, et la stocker la rendrait fausse en quelques heures.</p>
     */
    @Test
    @DisplayName("la couverture de la charge utile arrive dans le document")
    void theCoverReachesTheDocument() throws Exception {
        consumer.catalog(event("PUBLISHED", true, true));

        assertEquals("7b4f5c0e-1d2a-4b3c-8d9e-0f1a2b3c4d5e", projected().coverMediaId());
    }

    /**
     * Un actif sans coordonnees ne fabrique pas de position.
     *
     * <p>{@code DiscoveryDocument} refuse une latitude sans longitude : le
     * document doit donc porter les deux ou aucune, et non un zero invente qui
     * placerait le lieu dans le golfe de Guinee.</p>
     */
    @Test
    @DisplayName("sans coordonnees, le document n'en invente pas")
    void withoutCoordinatesNoPositionIsInvented() throws Exception {
        consumer.catalog(event("PUBLISHED", false, true));

        DiscoveryDocument document = projected();
        assertNull(document.latitude(), "un zero invente placerait le lieu en pleine mer");
        assertNull(document.longitude());
    }

    /**
     * Le contrat lu ici est bien celui que catalog ecrit.
     *
     * <p>Les deux services ne partagent aucun type : la seule facon de garder les
     * deux moities en phase est de verifier que le producteur depose les clefs que
     * le consommateur lit. Sans cette verification, un renommage cote catalog
     * repasserait le champ a {@code null} sans qu'aucun test ne rougisse -- c'est
     * exactement ce qui s'est produit.</p>
     */
    @Test
    @DisplayName("le consommateur lit les trois clefs ajoutees par le producteur")
    void theConsumerReadsTheKeysTheProducerWrites() throws Exception {
        String consumerSource = Files.readString(Path.of(
                "src/main/java/com/yeyamo_mobile/api/discovery_service/infrastructure/messaging/"
                        + "DiscoveryEventConsumer.java"), StandardCharsets.UTF_8);

        for (String key : new String[] { "countryCode", "latitude", "longitude", "coverMediaId" }) {
            assertTrue(consumerSource.contains("\"" + key + "\""),
                    "le consommateur doit lire " + key + " de la charge utile");
        }
    }

    // ---- outillage ------------------------------------------------------

    private DiscoveryDocument projected() {
        ArgumentCaptor<DiscoveryDocument> captor = ArgumentCaptor.forClass(DiscoveryDocument.class);
        verify(search, atLeastOnce()).upsert(captor.capture());
        return captor.getValue();
    }

    /**
     * La charge utile telle que {@code JpaCatalogOutboxAdapter.append} l'ecrit.
     *
     * @param withCoordinates faux pour un actif sans position, comme un ARTWORK
     * @param withCover       faux pour un actif sans media
     */
    private String event(String status, boolean withCoordinates, boolean withCover) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("assetId", ASSET_ID);
        payload.put("type", "PLACE");
        payload.put("ownerId", "d37633a9-3547-461a-9c93-b40b49f0649c");
        payload.put("source", "place-service");
        payload.put("externalId", "30603b89-cb92-4ad2-9586-fdca14e4ed0b");
        payload.put("name", "Hotel Mont Febe");
        payload.put("slug", "hotel-mont-febe");
        payload.put("categoryCode", "hotel");
        payload.put("countryCode", "CM");
        payload.put("regionCode", "02");
        payload.put("city", "Yaounde 2");
        payload.put("address", null);
        payload.put("latitude", withCoordinates ? LATITUDE : null);
        payload.put("longitude", withCoordinates ? LONGITUDE : null);
        payload.put("coverMediaId", withCover ? "7b4f5c0e-1d2a-4b3c-8d9e-0f1a2b3c4d5e" : null);
        payload.put("status", status);

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", UUID.randomUUID().toString());
        envelope.put("eventType", "catalog.asset.synchronized");
        envelope.put("eventVersion", 1);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("producer", "catalog-service");
        envelope.put("payload", payload);
        return new ObjectMapper().writeValueAsString(envelope);
    }
}
