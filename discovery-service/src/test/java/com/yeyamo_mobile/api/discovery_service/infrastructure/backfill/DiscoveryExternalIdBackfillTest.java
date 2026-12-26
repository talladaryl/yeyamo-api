package com.yeyamo_mobile.api.discovery_service.infrastructure.backfill;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import com.yeyamo_mobile.api.discovery_service.infrastructure.postgis.DiscoveryDocumentEntity;
import com.yeyamo_mobile.api.discovery_service.infrastructure.postgis.SpringDiscoveryDocumentRepository;

/**
 * 3b.2 - Le rattrapage de l'identifiant d'origine des documents de catalogue.
 *
 * <p><strong>Les donnees de production.</strong> Les six documents PLACE portent
 * {@code source_id = "catalog:<assetId>"} ; leurs actifs portent, eux,
 * l'identifiant du lieu chez place-service -- « Hotel Mont Febe » :
 * {@code 0e6838f8} au catalogue, {@code 30603b89} chez place-service. Le mobile
 * envoyait le premier et recevait 404.</p>
 *
 * <p><strong>Pourquoi la migration ne suffit pas.</strong> V5 ajoute la colonne ;
 * un {@code ADD COLUMN} laisse les lignes existantes a NUL. Et la synchronisation
 * qui les remplirait ne viendra pas : {@code place.publication_resync.v1} a deja
 * tourne et ne republiera pas.</p>
 */
class DiscoveryExternalIdBackfillTest {

    /** Les vraies valeurs de production, pour que le test parle du meme cas. */
    private static final String MONT_FEBE_ASSET = "0e6838f8-32ab-4904-a3ff-1b1b7a8afbdf";
    private static final String MONT_FEBE_PLACE = "30603b89-cb92-4ad2-9586-fdca14e4ed0b";

    private final SpringDiscoveryDocumentRepository documents = mock(SpringDiscoveryDocumentRepository.class);
    private final DiscoveryBackfillRepository marks = mock(DiscoveryBackfillRepository.class);

    // ---- ce qu'il remplit -------------------------------------------------

    @Test
    @DisplayName("Un identifiant d'origine nul est rempli depuis le catalogue")
    void anullExternalIdIsFilledFromTheCatalog() {
        DiscoveryDocumentEntity document = document("catalog:" + MONT_FEBE_ASSET, null);
        ExternalIdBackfill backfill = backfill(List.of(document), Map.of(MONT_FEBE_ASSET, MONT_FEBE_PLACE));

        assertEquals(1, backfill.backfillOnce());
        assertEquals(MONT_FEBE_PLACE, document.getExternalId());
        verify(documents).save(document);
    }

    /** Une valeur deja presente n'est jamais remplacee. */
    @Test
    @DisplayName("Un identifiant deja present n'est pas ecrase")
    void anExistingExternalIdIsNotOverwritten() {
        DiscoveryDocumentEntity document = document("catalog:" + MONT_FEBE_ASSET, "deja-la");
        ExternalIdBackfill backfill = backfill(List.of(document), Map.of(MONT_FEBE_ASSET, MONT_FEBE_PLACE));

        assertEquals(0, backfill.backfillOnce());
        assertEquals("deja-la", document.getExternalId());
        verify(documents, never()).save(any());
    }

    /**
     * {@code source_id} n'est JAMAIS reecrit.
     *
     * <p>C'est la cle de la projection : la changer orphelinerait le document et
     * en creerait un double a la prochaine synchronisation.</p>
     */
    @Test
    @DisplayName("source_id n'est jamais reecrit")
    void thesourceIdIsNeverRewritten() {
        DiscoveryDocumentEntity document = document("catalog:" + MONT_FEBE_ASSET, null);
        backfill(List.of(document), Map.of(MONT_FEBE_ASSET, MONT_FEBE_PLACE)).backfillOnce();

        assertEquals("catalog:" + MONT_FEBE_ASSET, document.getSourceId());
    }

    @Test
    @DisplayName("Un actif inconnu du catalogue garde son nul")
    void anassetUnknownToTheCatalogKeepsItsNull() {
        DiscoveryDocumentEntity document = document("catalog:" + MONT_FEBE_ASSET, null);
        ExternalIdBackfill backfill = backfill(List.of(document), Map.of());

        assertEquals(0, backfill.backfillOnce());
        assertNull(document.getExternalId());
    }

    // ---- ce qu'il ne regarde pas ------------------------------------------

    @Test
    @DisplayName("Seuls les documents du catalogue portent un identifiant d'origine")
    void onlyCatalogDocumentsHaveAnExternalId() {
        // Un contenu ou une fiche de culture n'a pas de proprietaire chez catalog.
        assertNull(ExternalIdBackfill.assetIdOf("content:1885ea8e"));
        assertNull(ExternalIdBackfill.assetIdOf("culture:abc"));
        assertNull(ExternalIdBackfill.assetIdOf(null));
        assertNull(ExternalIdBackfill.assetIdOf("catalog:"), "un prefixe seul n'est pas un identifiant");
        assertNull(ExternalIdBackfill.assetIdOf("catalog:   "));
        assertEquals(MONT_FEBE_ASSET, ExternalIdBackfill.assetIdOf("catalog:" + MONT_FEBE_ASSET));
    }

    // ---- idempotence et robustesse ----------------------------------------

    @Test
    @DisplayName("Un rattrapage deja joue ne rejoue rien")
    void analreadyCompletedBackfillDoesNothing() {
        when(marks.existsById(ExternalIdBackfill.RUN_ID)).thenReturn(true);
        ExternalIdBackfill backfill = backfill(List.of(document("catalog:" + MONT_FEBE_ASSET, null)), Map.of());

        assertEquals(0, backfill.backfillOnce());
        verify(documents, never()).findCatalogDocumentsWithoutExternalId(any());
        verify(marks, never()).save(any());
    }

    @Test
    @DisplayName("Sans jeton interne, le rattrapage est reporte, pas marque")
    void withoutAnInternalTokenTheBackfillIsPostponedNotMarked() {
        ExternalIdBackfill backfill = new RecordingBackfill(documents, marks, "", Map.of());

        assertEquals(0, backfill.backfillOnce());
        verify(marks, never()).save(any());
    }

    @Test
    @DisplayName("Un echec du catalogue ne fait pas echouer le demarrage")
    void afailureDoesNotBreakStartup() {
        ExternalIdBackfill backfill = new ExternalIdBackfill(documents, marks, "http://catalog", "jeton-de-test") {
            @Override
            Map<String, String> externalIdsOf(List<String> assetIds) {
                throw new IllegalStateException("catalog-service indisponible");
            }
        };
        when(documents.findCatalogDocumentsWithoutExternalId(any()))
                .thenReturn(List.of(document("catalog:" + MONT_FEBE_ASSET, null)));

        backfill.run(null);

        verify(marks, never()).save(any());
    }

    @Test
    @DisplayName("Une page qui ne progresse plus arrete la boucle")
    void astalledPageStopsTheLoop() {
        ExternalIdBackfill backfill = backfill(List.of(document("catalog:" + MONT_FEBE_ASSET, null)), Map.of());

        backfill.backfillOnce();

        verify(documents, org.mockito.Mockito.atMost(2)).findCatalogDocumentsWithoutExternalId(any());
    }

    // ---- outillage ---------------------------------------------------------

    private ExternalIdBackfill backfill(List<DiscoveryDocumentEntity> batch, Map<String, String> known) {
        when(documents.findCatalogDocumentsWithoutExternalId(any(Pageable.class))).thenAnswer(invocation ->
                batch.stream().filter(document -> document.getExternalId() == null).toList());
        when(documents.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        return new RecordingBackfill(documents, marks, "jeton-de-test", known);
    }

    private static DiscoveryDocumentEntity document(String sourceId, String externalId) {
        DiscoveryDocumentEntity entity = new DiscoveryDocumentEntity();
        entity.setId(UUID.randomUUID());
        entity.setSourceId(sourceId);
        entity.setExternalId(externalId);
        return entity;
    }

    /** Le rattrapage, avec sa lecture chez catalog-service remplacee. */
    private static class RecordingBackfill extends ExternalIdBackfill {
        private final Map<String, String> known;

        RecordingBackfill(SpringDiscoveryDocumentRepository documents, DiscoveryBackfillRepository marks,
                String token, Map<String, String> known) {
            super(documents, marks, "http://catalog", token);
            this.known = known;
        }

        @Override
        Map<String, String> externalIdsOf(List<String> assetIds) {
            assertTrue(assetIds.size() <= ExternalIdBackfill.PAGE_SIZE, "la lecture doit rester paginee");
            Map<String, String> found = new LinkedHashMap<>();
            assetIds.forEach(id -> {
                String externalId = known.get(id);
                if (externalId != null) {
                    found.put(id, externalId);
                }
            });
            return found;
        }
    }
}
