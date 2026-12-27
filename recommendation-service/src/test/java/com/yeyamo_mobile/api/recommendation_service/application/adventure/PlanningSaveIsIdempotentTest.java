package com.yeyamo_mobile.api.recommendation_service.application.adventure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.recommendation_service.application.RecommendationQueryService;
import com.yeyamo_mobile.api.recommendation_service.application.port.RecommendationProjectionPort;
import com.yeyamo_mobile.api.recommendation_service.domain.AdventureRankedCandidate;
import com.yeyamo_mobile.api.recommendation_service.domain.Candidate;
import com.yeyamo_mobile.api.recommendation_service.domain.CandidateKind;
import com.yeyamo_mobile.api.recommendation_service.domain.RecommendationScore;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.AdventurePlanEntity;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.AdventurePlanRepository;
import com.yeyamo_mobile.shared.country.CountryConfigClient;

/**
 * AP 2.1 c - Enregistrer deux fois ne cree qu'un planning.
 *
 * <p><strong>Le defaut ferme.</strong> {@code AdventurePlanService.create} posait
 * un {@code UUID.randomUUID()} neuf a chaque appel. Un double appui, ou un renvoi
 * apres un reseau coupe, creait donc DEUX plannings identiques -- et l'ecran
 * d'apercu ne desactivait pas son bouton pendant l'envoi
 * ({@code adventure-plan.tsx}). « Mes plannings » se remplissait de doublons que
 * rien ne distinguait.</p>
 *
 * <p><strong>Pourquoi le rejeu est detecte AVANT la generation.</strong>
 * Recalculer un planning lit deux cents candidats et les classe. Le faire pour
 * jeter le resultat couterait, a chaque double appui, le travail complet.</p>
 */
class PlanningSaveIsIdempotentTest {

    private static final String USER = "user-1";
    private static final String KEY = "tentative-1";

    private final AdventurePlanRepository plans = mock(AdventurePlanRepository.class);
    private final RecommendationProjectionPort projections = mock(RecommendationProjectionPort.class);
    private final RecommendationQueryService ranking = mock(RecommendationQueryService.class);
    private final CountryConfigClient countries = mock(CountryConfigClient.class);
    private AdventurePlanService service;

    /** Les plannings enregistres, indexes par cle de tentative : un depot FIDELE. */
    private final Map<String, AdventurePlanEntity> stored = new HashMap<>();

    @BeforeEach
    void setUp() {
        service = new AdventurePlanService(plans, projections, ranking, countries);
        when(countries.getCountry("CM")).thenReturn(new CountryConfigClient.CountryConfig("CM", "Cameroon", "LIVE",
                true, true, true, true, true, true, true, true, true, true, "fr", "Africa/Douala", "XAF"));
        when(projections.activeCandidates(AdventurePlanService.MAX_CANDIDATES))
                .thenReturn(List.of(place("mont-febe")));
        when(ranking.rankForAdventure(eq(USER), anyList(), anySet())).thenAnswer(invocation -> {
            List<Candidate> candidates = invocation.getArgument(1);
            return candidates.stream()
                    .map(candidate -> new AdventureRankedCandidate(candidate,
                            new RecommendationScore(1d, Map.of())))
                    .toList();
        });
        /*
         * Le depot relit ce qu'il vient d'ecrire, comme le vrai le fait dans la
         * meme transaction. Un simple `mock` rendrait toujours vide, et le second
         * appel creerait un planning -- le test passerait alors qu'il ne devrait
         * pas.
         */
        when(plans.save(any())).thenAnswer(invocation -> {
            AdventurePlanEntity plan = invocation.getArgument(0);
            if (plan.getIdempotencyKey() != null) {
                stored.put(plan.getIdempotencyKey(), plan);
            }
            return plan;
        });
        when(plans.findByUserIdAndIdempotencyKey(eq(USER), any()))
                .thenAnswer(invocation -> Optional.ofNullable(stored.get(invocation.getArgument(1))));
    }

    @Test
    @DisplayName("deux envois sous la meme cle rendent le MEME planning")
    void twosendsUnderTheSameKeyGiveTheSamePlan() {
        var first = service.create(USER, request(), KEY);
        var second = service.create(USER, request(), KEY);

        assertEquals(first.id(), second.id(), "le second envoi doit rendre le planning deja enregistre");
        verify(plans, times(1)).save(any());
        assertEquals(1, stored.size(), "un seul planning en base");
    }

    @Test
    @DisplayName("le second envoi ne recalcule rien")
    void thesecondSendRecomputesNothing() {
        service.create(USER, request(), KEY);
        service.create(USER, request(), KEY);

        // Une seule generation : la lecture des candidats n'a lieu qu'une fois.
        verify(projections, times(1)).activeCandidates(AdventurePlanService.MAX_CANDIDATES);
    }

    @Test
    @DisplayName("deux cles differentes donnent deux plannings")
    void twodifferentKeysGiveTwoPlans() {
        var first = service.create(USER, request(), "tentative-1");
        var second = service.create(USER, request(), "tentative-2");

        assertNotEquals(first.id(), second.id());
        verify(plans, times(2)).save(any());
    }

    /**
     * Sans cle, le comportement d'avant.
     *
     * <p>Une version de l'application deja installee n'envoie pas l'en-tete :
     * l'exiger la refuserait.</p>
     */
    @Test
    @DisplayName("sans cle, chaque envoi cree un planning, comme avant")
    void withoutAKeyEachSendCreatesAPlanAsBefore() {
        var first = service.create(USER, request());
        var second = service.create(USER, request());

        assertNotEquals(first.id(), second.id());
        verify(plans, never()).findByUserIdAndIdempotencyKey(any(), any());
    }

    @Test
    @DisplayName("une cle vide vaut une absence de cle")
    void anemptyKeyCountsAsNoKey() {
        service.create(USER, request(), "   ");

        verify(plans, never()).findByUserIdAndIdempotencyKey(any(), any());
        assertTrue(stored.isEmpty(), "aucune cle n'est enregistree");
    }

    // ---- La migration qui porte la colonne ---------------------------------------

    @Test
    @DisplayName("la migration est idempotente et son index n'est pas partiel")
    void themigrationIsIdempotentAndItsIndexIsNotPartial() throws IOException {
        String file = Files.readString(
                Path.of("src/main/resources/db/migration/V9__adventure_plan_idempotency.sql"),
                StandardCharsets.UTF_8).replace("\r\n", "\n");
        // Les COMMENTAIRES expliquent precisement pourquoi il n'y a pas de clause
        // WHERE : les chercher dedans ferait rougir le test sur son propre sujet.
        String migration = java.util.Arrays.stream(file.split("\n"))
                .filter(line -> !line.trim().startsWith("--"))
                .collect(java.util.stream.Collectors.joining("\n"));

        assertTrue(migration.contains("ADD COLUMN IF NOT EXISTS idempotency_key"), "idempotente");
        assertTrue(migration.contains("CREATE UNIQUE INDEX IF NOT EXISTS uk_adventure_plan_idempotency"),
                "l'unicite est posee une seule fois");
        assertTrue(migration.contains("ON adventure_plans(user_id, idempotency_key)"),
                "la cle est portee par le compte");
        assertTrue(!migration.toUpperCase(java.util.Locale.ROOT).contains(" WHERE "),
                "aucun index partiel : la regle du projet l'interdit");
        assertTrue(!migration.toUpperCase(java.util.Locale.ROOT).contains("DELETE")
                        && !migration.toUpperCase(java.util.Locale.ROOT).contains("TRUNCATE"),
                "ni DELETE ni TRUNCATE");
        assertTrue(!migration.contains("UPDATE"), "aucune valeur existante n'est ecrasee");
    }

    /** Les lignes deja enregistrees gardent une cle nulle, et ne se genent pas. */
    @Test
    @DisplayName("les lignes existantes restent sans cle")
    void existingRowsStayWithoutAKey() {
        AdventurePlanEntity legacy = new AdventurePlanEntity();

        assertNull(legacy.getIdempotencyKey(),
                "une ligne d'avant la migration n'a pas de cle, et deux NULL ne s'opposent pas dans un index unique");
    }

    // ---- Outillage ----------------------------------------------------------------

    private AdventurePlanRequest request() {
        return new AdventurePlanRequest("CM", LocalDate.of(2026, 10, 5), LocalDate.of(2026, 10, 5),
                LocalTime.of(9, 0), LocalTime.of(17, 0), AdventurePartyType.SOLO, List.of("culture"), null);
    }

    private static Candidate place(String id) {
        return new Candidate("catalog:" + id, id, CandidateKind.PLACE, id, "culture", null, "CM", "fr",
                null, null, 0, true, java.time.Instant.now(), java.time.Instant.now(), null, null, null,
                "Yaounde", null, null);
    }
}
