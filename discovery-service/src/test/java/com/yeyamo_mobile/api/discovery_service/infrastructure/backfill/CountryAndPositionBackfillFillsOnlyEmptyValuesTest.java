package com.yeyamo_mobile.api.discovery_service.infrastructure.backfill;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.web.client.ResourceAccessException;

import com.yeyamo_mobile.api.discovery_service.infrastructure.postgis.DiscoveryDocumentEntity;
import com.yeyamo_mobile.api.discovery_service.infrastructure.postgis.SpringDiscoveryDocumentRepository;

/**
 * P1 2 - Le rattrapage ne remplit QUE les vides, et il reessaie seul.
 *
 * <p><strong>Le releve du 27/12, 12:24.</strong> Sept documents PLACE,
 * {@code country_code} vide et {@code location} nulle pour les sept, alors que
 * {@code catalog_assets} portait {@code CM} et des coordonnees. La recherche
 * d'Explorer filtre sur le pays et « Pres de vous » exige une position : les deux
 * sections ne pouvaient rien rendre.</p>
 *
 * <p>Ce test eprouve les trois promesses du rattrapage : il remplit les vides, il
 * n'ecrase rien, et il ne pose jamais une demi-position.</p>
 */
class CountryAndPositionBackfillFillsOnlyEmptyValuesTest {

    private static final String MONT_FEBE_ASSET = "0e6838f8-32ab-4904-a3ff-1b1b7a8afbdf";
    private static final double LATITUDE = 3.8765;
    private static final double LONGITUDE = 11.4982;

    private final SpringDiscoveryDocumentRepository documents = mock(SpringDiscoveryDocumentRepository.class);
    private final DiscoveryBackfillRepository marks = mock(DiscoveryBackfillRepository.class);

    // ---- ce qu'il remplit --------------------------------------------------

    @Test
    @DisplayName("un document sans pays ni position recoit les deux")
    void adocumentWithoutCountryOrPositionReceivesBoth() {
        DiscoveryDocumentEntity document = document("catalog:" + MONT_FEBE_ASSET, null, null);
        withBatch(document);

        retrying(cursor -> page(MONT_FEBE_ASSET, "CM", LATITUDE, LONGITUDE)).attempt(0);

        assertEquals("CM", document.getCountryCode());
        assertEquals(LATITUDE, document.getLatitude(), 0.000001);
        assertEquals(LONGITUDE, document.getLongitude(), 0.000001);
        verify(marks).save(any());
    }

    @Test
    @DisplayName("une valeur deja posee n'est jamais ecrasee")
    void anexistingValueIsNeverOverwritten() {
        DiscoveryDocumentEntity document = document("catalog:" + MONT_FEBE_ASSET, "GA", 1.0);
        // La requete ne le rendrait pas, mais on force le cas pour prouver la regle.
        when(documents.findCatalogDocumentsWithoutCountryOrPosition(any(Pageable.class)))
                .thenReturn(List.of(document));
        when(documents.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        withTruthfulMarks();

        retrying(cursor -> page(MONT_FEBE_ASSET, "CM", LATITUDE, LONGITUDE)).attempt(0);

        assertEquals("GA", document.getCountryCode(), "un pays pose ne bouge pas");
        assertEquals(1.0, document.getLatitude(), 0.000001, "une position posee ne bouge pas");
        verify(documents, never()).save(any());
    }

    /**
     * Jamais une demi-position.
     *
     * <p>{@code DiscoveryDocument} refuse une latitude sans longitude, et
     * {@code location} est une colonne CALCULEE a partir des deux : une moitie
     * poserait un point en pleine mer, au large du golfe de Guinee.</p>
     */
    @Test
    @DisplayName("une position incomplete chez catalog n'est pas recopiee")
    void anincompletePositionIsNotCopied() {
        DiscoveryDocumentEntity document = document("catalog:" + MONT_FEBE_ASSET, null, null);
        withBatch(document);

        retrying(cursor -> page(MONT_FEBE_ASSET, "CM", LATITUDE, null)).attempt(0);

        assertEquals("CM", document.getCountryCode(), "le pays, lui, est utilisable seul");
        assertNull(document.getLatitude(), "une moitie de position n'est pas une position");
        assertNull(document.getLongitude());
    }

    /** Le rattrapage ne touche ni la cle de projection ni l'identifiant d'origine. */
    @Test
    @DisplayName("source_id et external_id ne bougent jamais")
    void thesourceIdAndExternalIdNeverMove() {
        DiscoveryDocumentEntity document = document("catalog:" + MONT_FEBE_ASSET, null, null);
        document.setExternalId("30603b89-cb92-4ad2-9586-fdca14e4ed0b");
        document.setTitle("Hotel Mont Febe");
        withBatch(document);

        retrying(cursor -> page(MONT_FEBE_ASSET, "CM", LATITUDE, LONGITUDE)).attempt(0);

        assertEquals("catalog:" + MONT_FEBE_ASSET, document.getSourceId());
        assertEquals("30603b89-cb92-4ad2-9586-fdca14e4ed0b", document.getExternalId());
        assertEquals("Hotel Mont Febe", document.getTitle());
    }

    // ---- il reessaie seul ---------------------------------------------------

    @Test
    @DisplayName("un echec de catalog declenche un nouvel essai, sans marque")
    void afailureTriggersAnotherAttemptWithoutMarking() {
        withBatch(document("catalog:" + MONT_FEBE_ASSET, null, null));
        Retrying backfill = retrying(failing());

        backfill.attempt(0);

        assertEquals(List.of(1, 2, 5, 10, 15, 15, 15, 15), backfill.waits.subList(0, 8),
                "les memes paliers que l'autre rattrapage, et jamais d'abandon");
        assertEquals("ResourceAccessException", backfill.reasons.get(0));
        verify(marks, never()).save(any());
    }

    @Test
    @DisplayName("des que catalog repond, il remplit et se marque UNE fois")
    void assoonAsTheCatalogAnswersItFillsAndMarksOnce() {
        DiscoveryDocumentEntity document = document("catalog:" + MONT_FEBE_ASSET, null, null);
        withBatch(document);

        AtomicInteger calls = new AtomicInteger();
        Retrying backfill = retrying(cursor -> {
            if (calls.getAndIncrement() < 2) {
                throw new ResourceAccessException("catalog injoignable");
            }
            return page(MONT_FEBE_ASSET, "CM", LATITUDE, LONGITUDE);
        });

        backfill.attempt(0);

        assertEquals("CM", document.getCountryCode());
        assertEquals(List.of(1, 2), backfill.waits, "deux attentes, puis plus rien");
        verify(marks).save(any());
    }

    @Test
    @DisplayName("un rattrapage deja marque ne relit rien")
    void analreadyMarkedBackfillReadsNothing() {
        when(marks.existsById(CountryAndPositionBackfill.RUN_ID)).thenReturn(true);

        retrying(failing()).attempt(0);

        verify(documents, never()).findCatalogDocumentsWithoutCountryOrPosition(any());
    }

    @Test
    @DisplayName("sans jeton interne, il reessaie au lieu de renoncer")
    void withoutAnInternalTokenItRetriesInsteadOfGivingUp() {
        Retrying backfill = new Retrying(documents, marks, "", failing());

        backfill.attempt(0);

        assertTrue(!backfill.waits.isEmpty());
        assertEquals("NOT_COMPLETED", backfill.reasons.get(0));
        verify(marks, never()).save(any());
    }

    /** Aucune donnee dans le journal : ni titre, ni ville, ni coordonnee. */
    @Test
    @DisplayName("le journal ne porte que la raison et un compte")
    void thelogCarriesOnlyTheReasonAndACount() throws Exception {
        String source = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/com/yeyamo_mobile/api/discovery_service/infrastructure/backfill",
                "CountryAndPositionBackfill.java"));
        for (String line : source.split("\n")) {
            if (!line.contains("log.info") && !line.contains("log.warn")) {
                continue;
            }
            assertTrue(!line.contains("Latitude") && !line.contains("getTitle")
                            && !line.contains("CountryCode") && !line.contains("sourceId"),
                    "aucune donnee de lieu dans le journal : " + line.trim());
        }
    }

    // ---- outillage ----------------------------------------------------------

    /** Une page de la route interne, telle que catalog la rend. */
    private static Map<String, Object> page(String assetId, String countryCode, Double latitude, Double longitude) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("assetId", assetId);
        row.put("source", "place-service");
        row.put("externalId", "30603b89-cb92-4ad2-9586-fdca14e4ed0b");
        row.put("status", "PUBLISHED");
        row.put("countryCode", countryCode);
        row.put("latitude", latitude);
        row.put("longitude", longitude);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", List.of(row));
        // `nextCursor` absent = derniere page. `Map.of` refuserait une valeur nulle.
        return body;
    }

    private static Pages failing() {
        return cursor -> { throw new ResourceAccessException("I/O error on GET"); };
    }

    private Retrying retrying(Pages pages) {
        return new Retrying(documents, marks, "jeton-de-test", pages);
    }

    /** Le depot de marques, FIDELE : une marque ecrite se relit. */
    private void withTruthfulMarks() {
        java.util.Set<String> written = new java.util.HashSet<>();
        when(marks.save(any())).thenAnswer(invocation -> {
            written.add(((DiscoveryBackfillEntity) invocation.getArgument(0)).getId());
            return invocation.getArgument(0);
        });
        when(marks.existsById(any())).thenAnswer(invocation -> written.contains(invocation.getArgument(0)));
    }

    /** Un lot a rattraper, et de quoi ecrire. La requete rend ce qui reste vide. */
    private void withBatch(DiscoveryDocumentEntity... batch) {
        withTruthfulMarks();
        when(documents.findCatalogDocumentsWithoutCountryOrPosition(any(Pageable.class))).thenAnswer(invocation ->
                java.util.Arrays.stream(batch)
                        .filter(document -> document.getCountryCode() == null
                                || document.getCountryCode().isBlank()
                                || document.getLatitude() == null)
                        .toList());
        when(documents.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static DiscoveryDocumentEntity document(String sourceId, String countryCode, Double latitude) {
        DiscoveryDocumentEntity entity = new DiscoveryDocumentEntity();
        entity.setId(UUID.randomUUID());
        entity.setSourceId(sourceId);
        entity.setCountryCode(countryCode);
        entity.setLatitude(latitude);
        if (latitude != null) {
            entity.setLongitude(LONGITUDE);
        }
        return entity;
    }

    /** Ce que catalog rend, double. */
    private interface Pages {
        Map<?, ?> page(String cursor);
    }

    /**
     * Le rattrapage, avec son planificateur remplace par un appel DIRECT.
     *
     * <p>Attendre une minute dans un test n'a pas de sens : on remplace l'attente
     * par son enregistrement. La borne a huit essais evite une recursion sans fin
     * quand la panne est permanente -- c'est le test qui s'arrete, pas la regle.</p>
     */
    private static class Retrying extends CountryAndPositionBackfill {
        final List<Integer> waits = new ArrayList<>();
        final List<String> reasons = new ArrayList<>();
        final AtomicInteger attempts = new AtomicInteger();
        private final Pages pages;

        Retrying(SpringDiscoveryDocumentRepository documents, DiscoveryBackfillRepository marks,
                String token, Pages pages) {
            super(documents, marks, "http://catalog", token);
            this.pages = pages;
        }

        @Override
        Map<?, ?> fetchPage(String cursor) {
            return pages.page(cursor);
        }

        @Override
        void attempt(int attempt) {
            if (attempts.incrementAndGet() > 8) {
                return;
            }
            super.attempt(attempt);
        }

        @Override
        void scheduleRetry(int attempt, String reason) {
            waits.add(ExternalIdBackfill.RETRY_MINUTES[
                    Math.min(attempt, ExternalIdBackfill.RETRY_MINUTES.length - 1)]);
            reasons.add(reason);
            attempt(attempt + 1);
        }
    }
}
