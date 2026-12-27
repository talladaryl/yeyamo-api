package com.yeyamo_mobile.api.feed_service.infrastructure.backfill;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import com.yeyamo_mobile.api.feed_service.application.port.FeedProjectionPort;

/**
 * AP 1.4 - Les blocages anterieurs a H1 entrent enfin dans la projection du fil.
 *
 * <p><strong>Ce qu'on a constate.</strong> feed-service tient sa propre copie des
 * blocages ({@code feed_blocked_authors}, migration V12), alimentee par l'evenement
 * {@code social.blocked}. Les blocages poses AVANT H1 n'ont jamais produit cet
 * evenement : 55 bloque 5 depuis le 08/12, et la projection ne le sait pas. Le fil
 * de 55 peut donc encore lui servir une publication de 5.</p>
 *
 * <p><strong>Pourquoi il ne republie pas l'evenement.</strong> Republier
 * {@code social.blocked} depuis user-service notifierait a nouveau. Relire l'etat
 * par une route interne est le seul chemin qui ne declenche rien d'autre.</p>
 */
class ExistingBlocksAreReplayedIntoFeedProjectionTest {

    private static final String BLOCKER = "55";
    private static final String BLOCKED = "5";

    private final FeedProjectionPort projection = mock(FeedProjectionPort.class);
    private final FeedProjectionBackfillRepository marks = mock(FeedProjectionBackfillRepository.class);

    // ---- Ce qu'il rejoue ------------------------------------------------------

    @Test
    @DisplayName("le blocage de 55 sur 5 entre dans la projection")
    void theblockOf55On5EntersTheProjection() {
        withTruthfulMarks();
        Retrying backfill = retrying(onePage(pair(BLOCKER, BLOCKED)));

        assertEquals(1, backfill.backfillOnce());

        verify(projection).blockAuthor(BLOCKER, BLOCKED);
        verify(marks).save(any());
    }

    @Test
    @DisplayName("il parcourt toutes les pages, par curseur sur le couple")
    void itwalksEveryPageByCursorOnThePair() {
        withTruthfulMarks();
        AtomicInteger calls = new AtomicInteger();
        Retrying backfill = retrying((afterBlocker, afterBlocked) -> {
            if (calls.getAndIncrement() == 0) {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("items", List.of(pair("10", "11")));
                body.put("nextBlocker", "10");
                body.put("nextBlocked", "11");
                return body;
            }
            // La seconde page doit demander la suite du dernier couple.
            assertEquals("10", afterBlocker);
            assertEquals("11", afterBlocked);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("items", List.of(pair(BLOCKER, BLOCKED)));
            return body;
        });

        assertEquals(2, backfill.backfillOnce());
        verify(projection).blockAuthor("10", "11");
        verify(projection).blockAuthor(BLOCKER, BLOCKED);
    }

    /**
     * Il n'EFFACE jamais rien.
     *
     * <p>Un deblocage se propage par son propre evenement ; supprimer ici
     * effacerait un blocage pose entre-temps.</p>
     */
    @Test
    @DisplayName("aucun deblocage n'est jamais prononce")
    void nounblockIsEverPronounced() {
        withTruthfulMarks();

        retrying(onePage(pair(BLOCKER, BLOCKED))).backfillOnce();

        verify(projection, never()).unblockAuthor(any(), any());
    }

    /** Un couple incomplet ou reflexif est ignore, sans faire echouer le lot. */
    @Test
    @DisplayName("un couple incomplet ou reflexif est ignore")
    void anincompleteOrSelfPairIsIgnored() {
        withTruthfulMarks();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", List.of(
                pair(BLOCKER, BLOCKER),
                partial("blockerAuthUserId", "77"),
                pair(BLOCKER, BLOCKED)));
        Retrying backfill = retrying((afterBlocker, afterBlocked) -> body);

        assertEquals(1, backfill.backfillOnce(), "un seul couple utilisable");
        verify(projection, never()).blockAuthor(BLOCKER, BLOCKER);
        verify(projection).blockAuthor(BLOCKER, BLOCKED);
    }

    // ---- Idempotence et reessais ----------------------------------------------

    @Test
    @DisplayName("une fois marque, il ne rejoue plus rien")
    void oncemarkedItReplaysNothing() {
        when(marks.existsById(ExistingBlocksBackfill.RUN_ID)).thenReturn(true);

        assertEquals(0, retrying(failing()).backfillOnce());

        verify(projection, never()).blockAuthor(any(), any());
    }

    @Test
    @DisplayName("un echec de user-service declenche un nouvel essai, sans marque")
    void afailureTriggersAnotherAttemptWithoutMarking() {
        withTruthfulMarks();
        Retrying backfill = retrying(failing());

        backfill.attempt(0);

        assertEquals(List.of(1, 2, 5, 10, 15, 15, 15, 15), backfill.waits.subList(0, 8),
                "les memes paliers que les autres rattrapages, et jamais d'abandon");
        assertEquals("ResourceAccessException", backfill.reasons.get(0));
        verify(marks, never()).save(any());
    }

    @Test
    @DisplayName("des que user-service repond, il rejoue et se marque UNE fois")
    void assoonAsUserServiceAnswersItReplaysAndMarksOnce() {
        withTruthfulMarks();
        AtomicInteger calls = new AtomicInteger();
        Retrying backfill = retrying((afterBlocker, afterBlocked) -> {
            if (calls.getAndIncrement() < 2) {
                throw new ResourceAccessException("user-service injoignable");
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("items", List.of(pair(BLOCKER, BLOCKED)));
            return body;
        });

        backfill.attempt(0);

        verify(projection).blockAuthor(BLOCKER, BLOCKED);
        assertEquals(List.of(1, 2), backfill.waits, "deux attentes, puis plus rien");
        verify(marks).save(any());
    }

    @Test
    @DisplayName("sans jeton interne, il reessaie au lieu de renoncer")
    void withoutAnInternalTokenItRetriesInsteadOfGivingUp() {
        withTruthfulMarks();
        Retrying backfill = new Retrying(projection, marks, "", failing());

        backfill.attempt(0);

        assertTrue(!backfill.waits.isEmpty());
        assertEquals("NOT_COMPLETED", backfill.reasons.get(0));
        verify(marks, never()).save(any());
        verify(projection, never()).blockAuthor(any(), any());
    }

    /** Aucun couple de blocage dans le journal : cela dirait qui evite qui. */
    @Test
    @DisplayName("le journal ne porte qu'un compte et une raison")
    void thelogCarriesOnlyACountAndAReason() throws Exception {
        String source = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/com/yeyamo_mobile/api/feed_service/infrastructure/backfill",
                "ExistingBlocksBackfill.java"));
        for (String line : source.split("\n")) {
            if (!line.contains("log.info") && !line.contains("log.warn")) {
                continue;
            }
            assertTrue(!line.contains("blocker") && !line.contains("blocked") && !line.contains("pair"),
                    "aucun couple de blocage dans le journal : " + line.trim());
        }
    }

    // ---- Outillage --------------------------------------------------------------

    private static Map<String, Object> pair(String blocker, String blocked) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("blockerAuthUserId", blocker);
        row.put("blockedAuthUserId", blocked);
        return row;
    }

    private static Map<String, Object> partial(String field, String value) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put(field, value);
        return row;
    }

    /** Une seule page, sans suite. {@code Map.of} refuserait une valeur nulle. */
    private static Pages onePage(Map<String, Object> row) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", List.of(row));
        return (afterBlocker, afterBlocked) -> body;
    }

    private static Pages failing() {
        return (afterBlocker, afterBlocked) -> {
            throw new ResourceAccessException("I/O error on GET");
        };
    }

    private Retrying retrying(Pages pages) {
        return new Retrying(projection, marks, "jeton-de-test", pages);
    }

    /** Le depot de marques, FIDELE : une marque ecrite se relit. */
    private void withTruthfulMarks() {
        java.util.Set<String> written = new java.util.HashSet<>();
        when(marks.save(any())).thenAnswer(invocation -> {
            written.add(((FeedProjectionBackfillEntity) invocation.getArgument(0)).getId());
            return invocation.getArgument(0);
        });
        when(marks.existsById(any())).thenAnswer(invocation -> written.contains(invocation.getArgument(0)));
    }

    /** Ce que user-service rend, double. */
    private interface Pages {
        Map<?, ?> page(String afterBlocker, String afterBlocked);
    }

    /**
     * Le rattrapage, avec son planificateur remplace par un appel DIRECT.
     *
     * <p>Attendre une minute dans un test n'a pas de sens : on remplace l'attente
     * par son enregistrement. La borne a huit essais evite une recursion sans fin
     * quand la panne est permanente -- c'est le test qui s'arrete, pas la regle.</p>
     */
    private static class Retrying extends ExistingBlocksBackfill {
        final List<Integer> waits = new ArrayList<>();
        final List<String> reasons = new ArrayList<>();
        final AtomicInteger attempts = new AtomicInteger();
        private final Pages pages;

        Retrying(FeedProjectionPort projection, FeedProjectionBackfillRepository marks, String token, Pages pages) {
            super(projection, marks, "http://user-service", token);
            this.pages = pages;
        }

        @Override
        Map<?, ?> fetchPage(String afterBlocker, String afterBlocked) {
            return pages.page(afterBlocker, afterBlocked);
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
