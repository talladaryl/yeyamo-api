package com.yeyamo_mobile.api.discovery_service.infrastructure.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.discovery_service.application.DiscoveryProjectionService;
import com.yeyamo_mobile.api.discovery_service.application.port.DiscoveryCachePort;
import com.yeyamo_mobile.api.discovery_service.application.port.DiscoverySearchPort;
import com.yeyamo_mobile.api.discovery_service.domain.model.DiscoveryDocument;
import com.yeyamo_mobile.api.discovery_service.infrastructure.messaging.ProcessedEventRepository;

/**
 * H2 1.1 - Un etablissement publie par un partenaire entre dans l'index d'Explorer.
 *
 * <p><strong>Ce qu'on a constate.</strong>
 * {@code yeyamo_discovery.discovery_documents} contenait treize lignes, toutes de
 * type {@code CONTENT} : AUCUNE ligne {@code PLACE}, alors que cinq
 * etablissements etaient publies. La cause etait en amont -- la boite d'envoi des
 * actifs du catalogue n'etait relue par aucun relais, donc
 * {@code catalog.asset.synchronized} ne partait jamais -- mais il fallait aussi
 * verifier que, le message recu, le document entre bien dans l'index avec les
 * DEUX attributs qu'exige la requete d'Explorer
 * ({@code SpringDiscoveryDocumentRepository:22-23}) : {@code active=true} et
 * {@code launch_visibility} dans {@code ('PUBLIC','PUBLIC_HERITAGE')}.</p>
 */
class PartnerPublishedPlaceAppearsInExplorerTest {

    private static final String ASSET_ID = "22222222-2222-4222-8222-222222222222";

    /**
     * Des mocks plutot que des doublures ecrites a la main : les deux ports
     * portent une dizaine de methodes dont ce test n'utilise aucune, et une
     * doublure complete serait trois cents lignes qui ne prouvent rien.
     */
    private final DiscoverySearchPort search = mock(DiscoverySearchPort.class);
    private final DiscoveryCachePort cache = mock(DiscoveryCachePort.class);
    private final ProcessedEventRepository processed = mock(ProcessedEventRepository.class);
    private final DiscoveryEventConsumer consumer = new DiscoveryEventConsumer(
            new ObjectMapper(), new DiscoveryProjectionService(search, cache), processed);

    /** Le dernier document projete, capture a la volee. */
    private DiscoveryDocument projected() {
        ArgumentCaptor<DiscoveryDocument> captor = ArgumentCaptor.forClass(DiscoveryDocument.class);
        verify(search, atLeastOnce()).upsert(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("un actif PUBLISHED devient un document actif de type PLACE")
    void aPublishedAssetBecomesAnActivePlaceDocument() throws Exception {
        consumer.catalog(event("catalog.asset.synchronized", "PUBLISHED"));

        DiscoveryDocument document = projected();
        assertNotNull(document, "sans document, Explorer ne peut rien rendre");
        assertEquals("PLACE", document.type().name());
        assertEquals("catalog:" + ASSET_ID, document.sourceId());
        assertTrue(document.active(), "la requete d'Explorer exige active=true");
    }

    /** Un brouillon n'entre pas dans Explorer : il n'est pas publie. */
    @Test
    @DisplayName("un actif DRAFT reste inactif")
    void aDraftAssetStaysInactive() throws Exception {
        consumer.catalog(event("catalog.asset.synchronized", "DRAFT"));

        DiscoveryDocument document = projected();
        assertNotNull(document);
        assertFalse(document.active(), "un brouillon ne doit pas apparaitre dans Explorer");
    }

    /**
     * La visibilite de lancement, seconde condition de la requete d'Explorer.
     *
     * <p>Le consommateur ne la renseigne pas : c'est la valeur par defaut de
     * l'entite qui s'applique, et elle doit valoir {@code PUBLIC}. Si quelqu'un
     * la changeait, tous les lieux disparaitraient d'Explorer sans qu'aucun
     * journal ne le dise -- exactement le genre de panne silencieuse qu'on vient
     * de vivre.</p>
     */
    @Test
    @DisplayName("la visibilite de lancement par defaut est PUBLIC")
    void theDefaultLaunchVisibilityIsPublic() throws Exception {
        String entity = Files.readString(Path.of(
                "src/main/java/com/yeyamo_mobile/api/discovery_service/infrastructure/postgis/"
                        + "DiscoveryDocumentEntity.java"), StandardCharsets.UTF_8);

        assertTrue(entity.contains("private String launchVisibility = \"PUBLIC\""),
                "la valeur par defaut doit rester PUBLIC");

        String query = Files.readString(Path.of(
                "src/main/java/com/yeyamo_mobile/api/discovery_service/infrastructure/postgis/"
                        + "SpringDiscoveryDocumentRepository.java"), StandardCharsets.UTF_8);
        assertTrue(query.contains("d.launch_visibility in ('PUBLIC', 'PUBLIC_HERITAGE')"),
                "la requete d'Explorer doit bien filtrer sur cette colonne");
        assertTrue(query.contains("d.active=true"), "et sur active");
    }

    /** Un message rejoue ne reprojette pas. */
    @Test
    @DisplayName("un message rejoue n'est pas retraite")
    void aReplayedMessageIsNotProcessedTwice() throws Exception {
        String raw = event("catalog.asset.synchronized", "PUBLISHED");

        consumer.catalog(raw);
        // La reception est marquee : la seconde passe doit court-circuiter.
        when(processed.existsById(org.mockito.ArgumentMatchers.any())).thenReturn(true);
        consumer.catalog(raw);

        verify(search, times(1)).upsert(org.mockito.ArgumentMatchers.any());
    }

    private String event(String eventType, String status) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("assetId", ASSET_ID);
        payload.put("name", "Hotel Mont Febe");
        payload.put("type", "PLACE");
        payload.put("status", status);
        payload.put("categoryCode", "hotel");
        payload.put("regionCode", "02");
        payload.put("latitude", 3.8765);
        payload.put("longitude", 11.4982);

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", UUID.nameUUIDFromBytes((eventType + status).getBytes()).toString());
        envelope.put("eventType", eventType);
        envelope.put("eventVersion", 1);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("producer", "catalog-service");
        envelope.put("payload", payload);
        return new ObjectMapper().writeValueAsString(envelope);
    }

}
