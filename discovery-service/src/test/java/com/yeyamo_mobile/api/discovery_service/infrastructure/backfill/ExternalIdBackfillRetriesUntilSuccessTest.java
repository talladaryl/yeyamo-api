package com.yeyamo_mobile.api.discovery_service.infrastructure.backfill;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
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
 * 3b.2 - Le rattrapage reessaie SEUL jusqu'a reussir.
 *
 * <p><strong>L'incident du 27/12, 23:47 UTC.</strong> catalog a rendu un 200 avec
 * {@code durationMs=6415} puis coupe sa reponse en pleine serialisation
 * ({@code LazyInitializationException} sur {@code CatalogAssetEntity.mediaIds}).
 * discovery a journalise
 * {@code DISCOVERY_EXTERNAL_ID_BACKFILL_POSTPONED reason=ResourceAccessException}
 * -- et s'est arrete la. {@code discovery_backfills} est reste vide, et les six
 * documents PLACE sont restes sans identifiant d'origine.</p>
 *
 * <p><strong>Le defaut de conception.</strong> Un rattrapage qui ne se rejoue
 * qu'au prochain REDEMARRAGE n'est pas un rattrapage : il dependait d'un
 * evenement que personne ne declenche. Il se replanifie desormais lui-meme,
 * 1, 2, 5, 10 puis 15 minutes, sans jamais abandonner.</p>
 */
class ExternalIdBackfillRetriesUntilSuccessTest {

    private static final String MONT_FEBE_ASSET = "0e6838f8-32ab-4904-a3ff-1b1b7a8afbdf";
    private static final String MONT_FEBE_PLACE = "30603b89-cb92-4ad2-9586-fdca14e4ed0b";

    private final SpringDiscoveryDocumentRepository documents = mock(SpringDiscoveryDocumentRepository.class);
    private final DiscoveryBackfillRepository marks = mock(DiscoveryBackfillRepository.class);

    // ---- les paliers d'attente --------------------------------------------

    @Test
    @DisplayName("Les attentes sont 1, 2, 5, 10 puis 15 minutes")
    void thewaitsAreOneTwoFiveTenThenFifteen() {
        assertEquals(List.of(1, 2, 5, 10, 15),
                java.util.Arrays.stream(ExternalIdBackfill.RETRY_MINUTES).boxed().toList());
    }

    @Test
    @DisplayName("Au-dela du dernier palier, on reste a 15 minutes — jamais d'abandon")
    void beyondTheLastStepItStaysAtFifteen() {
        withBatch(document("catalog:" + MONT_FEBE_ASSET, null));
        Retrying backfill = retrying(failing());

        backfill.attempt(0);

        // Huit essais : les cinq paliers, puis 15 repete. Aucun arret.
        assertEquals(List.of(1, 2, 5, 10, 15, 15, 15, 15), backfill.waits.subList(0, 8));
        assertTrue(backfill.attempts.get() >= 8, "il ne doit jamais renoncer");
    }

    // ---- il reessaie, puis il s'arrete ------------------------------------

    @Test
    @DisplayName("Un echec de catalog declenche un nouvel essai")
    void afailureFromTheCatalogTriggersAnotherAttempt() {
        withBatch(document("catalog:" + MONT_FEBE_ASSET, null));
        Retrying backfill = retrying(failing());

        backfill.attempt(0);

        assertTrue(backfill.waits.size() >= 1);
        assertEquals("ResourceAccessException", backfill.reasons.get(0),
                "la raison journalisee est celle de l'incident");
        verify(marks, never()).save(any());
    }

    @Test
    @DisplayName("Des que catalog repond, il remplit et se marque UNE fois")
    void assoonAsTheCatalogAnswersItFillsAndMarksOnce() {
        DiscoveryDocumentEntity document = document("catalog:" + MONT_FEBE_ASSET, null);
        withBatch(document);

        // Deux echecs, puis une reponse.
        AtomicInteger calls = new AtomicInteger();
        Retrying backfill = retrying(cursor -> {
            if (calls.getAndIncrement() < 2) {
                throw new ResourceAccessException("catalog injoignable");
            }
            // `Map.of` REFUSE une valeur nulle : on omet `nextCursor`, qui se lit
            // alors comme absent — c'est-a-dire la derniere page.
            return Map.of("items", List.of(Map.of("assetId", MONT_FEBE_ASSET,
                    "source", "place-service", "externalId", MONT_FEBE_PLACE)));
        });

        backfill.attempt(0);

        assertEquals(MONT_FEBE_PLACE, document.getExternalId());
        assertEquals(List.of(1, 2), backfill.waits, "deux attentes, puis plus rien");
        verify(marks).save(any());
    }

    @Test
    @DisplayName("Un rattrapage deja marque ne reessaie pas")
    void analreadyMarkedBackfillDoesNotRetry() {
        // Ici la marque PRE-existe : le double fidele n'a pas lieu d'etre.
        when(marks.existsById(ExternalIdBackfill.RUN_ID)).thenReturn(true);
        Retrying backfill = retrying(failing());

        backfill.attempt(0);

        assertTrue(backfill.waits.isEmpty(), "rien a reessayer");
        verify(documents, never()).findCatalogDocumentsWithoutExternalId(any());
    }

    /**
     * Sans jeton interne, il reessaie aussi.
     *
     * <p>Le jeton peut arriver apres le demarrage -- une configuration rechargee,
     * un secret monte en retard. Renoncer laisserait les documents nuls pour
     * toujours.</p>
     */
    @Test
    @DisplayName("Sans jeton interne, il reessaie au lieu de renoncer")
    void withoutAnInternalTokenItRetriesInsteadOfGivingUp() {
        Retrying backfill = new Retrying(documents, marks, "", failing());

        backfill.attempt(0);

        assertTrue(backfill.waits.size() >= 1);
        assertEquals("NOT_COMPLETED", backfill.reasons.get(0));
        verify(marks, never()).save(any());
    }

    // ---- les garanties qui ne changent pas --------------------------------

    @Test
    @DisplayName("Il ne remplit que les nuls et ne reecrit jamais source_id")
    void itfillsOnlyNullsAndNeverRewritesTheSourceId() {
        DiscoveryDocumentEntity filled = document("catalog:" + MONT_FEBE_ASSET, "deja-la");
        // La requete ne le rendrait pas -- il n'est pas nul -- mais on force le cas
        // pour prouver que le rattrapage le laisse intact meme s'il le recevait.
        when(documents.findCatalogDocumentsWithoutExternalId(any(Pageable.class))).thenReturn(List.of(filled));
        when(documents.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        Retrying backfill = retrying(cursor -> Map.of("items", List.of(Map.of(
                "assetId", MONT_FEBE_ASSET, "source", "place-service", "externalId", MONT_FEBE_PLACE))));
        backfill.attempt(0);

        assertEquals("deja-la", filled.getExternalId(), "une valeur presente n'est pas ecrasee");
        assertEquals("catalog:" + MONT_FEBE_ASSET, filled.getSourceId(), "la cle de projection ne bouge jamais");
        verify(documents, never()).save(any());
    }

    @Test
    @DisplayName("Les delais vers catalog sont declares")
    void thetimeoutsTowardsTheCatalogAreDeclared() {
        // catalog a mis 6,4 s le 27/12 : 5 s de lecture n'etait pas assez.
        assertEquals(Duration.ofSeconds(3), ExternalIdBackfill.CONNECT_TIMEOUT);
        assertEquals(Duration.ofSeconds(15), ExternalIdBackfill.READ_TIMEOUT);
    }

    @Test
    @DisplayName("Le journal ne porte que la raison et un compte")
    void thelogCarriesOnlyTheReasonAndACount() throws Exception {
        String source = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/com/yeyamo_mobile/api/discovery_service/infrastructure/backfill",
                "ExternalIdBackfill.java"));
        for (String line : source.split("\n")) {
            if (!line.contains("log.info") && !line.contains("log.warn")) {
                continue;
            }
            assertTrue(!line.contains("externalId") && !line.contains("sourceId") && !line.contains("getTitle"),
                    "aucune charge utile dans le journal : " + line.trim());
        }
    }

    // ---- outillage ---------------------------------------------------------

    /** Une page toujours en echec, comme catalog le 27/12. */
    private static Pages failing() {
        return cursor -> { throw new ResourceAccessException("I/O error on GET"); };
    }

    /**
     * Le rattrapage seul : il ne piege PAS le depot.
     *
     * <p>La premiere version le faisait, et ecrasait le piege que chaque test
     * venait de poser -- le document rempli n'etait donc jamais celui que le test
     * observait. C'est ce qui l'a rendu rouge a sa premiere ecriture.</p>
     */
    private Retrying retrying(Pages pages) {
        return new Retrying(documents, marks, "jeton-de-test", pages);
    }

    /**
     * Le depot de marques, FIDELE : une marque ecrite se relit.
     *
     * <p>Un simple `mock` rendait toujours faux apres `save`, donc `attempt`
     * concluait « pas termine » et reprogrammait un essai apres un succes. Le vrai
     * depot, lui, relit ce qu'il vient d'ecrire dans la meme transaction -- c'est
     * ce que ce double reproduit.</p>
     */
    private void withTruthfulMarks() {
        java.util.Set<String> written = new java.util.HashSet<>();
        when(marks.save(any())).thenAnswer(invocation -> {
            written.add(((DiscoveryBackfillEntity) invocation.getArgument(0)).getId());
            return invocation.getArgument(0);
        });
        when(marks.existsById(any())).thenAnswer(invocation -> written.contains(invocation.getArgument(0)));
    }

    /** Un lot a rattraper, et de quoi ecrire. */
    private void withBatch(DiscoveryDocumentEntity... batch) {
        withTruthfulMarks();
        when(documents.findCatalogDocumentsWithoutExternalId(any(Pageable.class))).thenAnswer(invocation ->
                java.util.Arrays.stream(batch)
                        .filter(document -> document.getExternalId() == null)
                        .toList());
        when(documents.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static DiscoveryDocumentEntity document(String sourceId, String externalId) {
        DiscoveryDocumentEntity entity = new DiscoveryDocumentEntity();
        entity.setId(UUID.randomUUID());
        entity.setSourceId(sourceId);
        entity.setExternalId(externalId);
        return entity;
    }

    /** Ce que catalog rend, doublé. */
    private interface Pages {
        Map<?, ?> page(String cursor);
    }

    /**
     * Le rattrapage, avec son planificateur remplacé par un appel DIRECT.
     *
     * <p>Attendre une minute dans un test n'a pas de sens : on remplace l'attente
     * par son enregistrement, et on execute l'essai suivant tout de suite. La
     * borne a huit essais evite une recursion sans fin quand la panne est
     * permanente -- c'est le test qui s'arrete, pas la regle.</p>
     */
    private static class Retrying extends ExternalIdBackfill {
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
            waits.add(RETRY_MINUTES[Math.min(attempt, RETRY_MINUTES.length - 1)]);
            reasons.add(reason);
            attempt(attempt + 1);
        }
    }
}
