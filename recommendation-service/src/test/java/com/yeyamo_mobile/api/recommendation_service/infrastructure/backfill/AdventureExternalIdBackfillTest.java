package com.yeyamo_mobile.api.recommendation_service.infrastructure.backfill;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import com.yeyamo_mobile.api.recommendation_service.domain.CandidateKind;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.AdventurePlanItemEntity;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.AdventurePlanItemRepository;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.CandidateEntity;
import com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence.CandidateRepository;

/**
 * F5 a -- le RATTRAPAGE de l'identifiant de fiche des candidats de type lieu.
 *
 * <p><strong>Pourquoi il existe.</strong> {@code V10} ajoute
 * {@code external_id}, mais un {@code ADD COLUMN} laisse les lignes existantes a
 * NUL -- c'est son contrat. Et aucune synchronisation ne viendra les remplir :
 * catalog-service ne republie pas ses actifs. Sans rattrapage, les candidats de
 * type lieu deja projetes resteraient sans identifiant de fiche, et leurs
 * propositions de planning NON touchables -- parce que, pour un lieu, retomber
 * sur {@code target_id} ouvrirait une mauvaise fiche (F5 b).</p>
 *
 * <p>Les quatre garanties eprouvees ici : aucune valeur existante ecrasee, la
 * marque qui empeche de se rejouer, la borne qui empeche une boucle sans fin, et
 * un demarrage que rien ne bloque.</p>
 */
class AdventureExternalIdBackfillTest {

    private final CandidateRepository candidates = mock(CandidateRepository.class);
    private final AdventurePlanItemRepository items = mock(AdventurePlanItemRepository.class);
    private final RecommendationBackfillRepository marks = mock(RecommendationBackfillRepository.class);

    /** Le rattrapage, avec la lecture de catalog remplacee : aucun reseau. */
    private AdventureExternalIdBackfill backfill(Map<String, String> catalogue) {
        return new AdventureExternalIdBackfill(candidates, items, marks, "http://catalog", "jeton") {
            @Override
            Map<String, String> externalIdsOf(List<String> assetIds) {
                Map<String, String> found = new java.util.LinkedHashMap<>();
                assetIds.stream().filter(catalogue::containsKey)
                        .forEach(assetId -> found.put(assetId, catalogue.get(assetId)));
                return found;
            }
        };
    }

    private static CandidateEntity place(String assetId, String externalId) {
        CandidateEntity candidate = new CandidateEntity();
        candidate.setSourceId("catalog:" + assetId);
        candidate.setTargetId(assetId);
        candidate.setKind(CandidateKind.PLACE);
        candidate.setExternalId(externalId);
        return candidate;
    }

    /** La requete rend la page 0 tant qu'il reste des lignes non remplies. */
    private void serve(List<CandidateEntity> batch) {
        when(candidates.findPlaceCandidatesWithoutExternalId(any(Pageable.class))).thenAnswer(invocation -> {
            List<CandidateEntity> remaining = new ArrayList<>(batch.stream()
                    .filter(candidate -> candidate.getExternalId() == null).toList());
            return remaining;
        });
        when(items.findBySourceIdAndExternalIdIsNull(any())).thenReturn(List.of());
    }

    @Test
    @DisplayName("Un candidat de lieu sans identifiant reçoit celui du catalogue")
    void anemptyExternalIdIsFilled() {
        CandidateEntity candidate = place("asset-1", null);
        serve(List.of(candidate));

        int filled = backfill(Map.of("asset-1", "place-7")).backfillOnce();

        assertAll(
                () -> assertEquals(1, filled),
                () -> assertEquals("place-7", candidate.getExternalId()),
                // Ni la cle de la projection, ni la cible : les reecrire
                // orphelinerait le candidat.
                () -> assertEquals("catalog:asset-1", candidate.getSourceId()),
                () -> assertEquals("asset-1", candidate.getTargetId()));
    }

    @Test
    @DisplayName("Une valeur déjà présente n'est jamais écrasée")
    void anexistingValueIsNeverOverwritten() {
        CandidateEntity candidate = place("asset-1", "choisi-a-la-main");
        // La requete ne rend que les NULS : celui-ci n'y figure meme pas.
        when(candidates.findPlaceCandidatesWithoutExternalId(any(Pageable.class))).thenReturn(List.of());
        when(items.findBySourceIdAndExternalIdIsNull(any())).thenReturn(List.of());

        int filled = backfill(Map.of("asset-1", "place-7")).backfillOnce();

        assertAll(
                () -> assertEquals(0, filled),
                () -> assertEquals("choisi-a-la-main", candidate.getExternalId()),
                () -> verify(candidates, never()).save(any(CandidateEntity.class)));
    }

    /**
     * Le candidat que catalog NE CONNAIT PAS ne fait pas tourner la boucle sans
     * fin.
     *
     * <p>La requete rend toujours la page 0 : une ligne remplie sort du resultat,
     * mais une ligne qu'on ne peut pas remplir y resterait en tete. La comparaison
     * d'un tour a l'autre l'arrete.</p>
     */
    @Test
    @DisplayName("Un candidat inconnu du catalogue n'enferme pas dans une boucle")
    void anunknownAssetDoesNotLoopForever() {
        CandidateEntity inconnu = place("asset-absent", null);
        serve(List.of(inconnu));

        int filled = backfill(Map.of("asset-1", "place-7")).backfillOnce();

        assertAll(
                () -> assertEquals(0, filled),
                () -> assertNull(inconnu.getExternalId()),
                // La marque est quand meme posee : le rattrapage a fait ce qu'il
                // pouvait, et le relancer a chaque demarrage ne changerait rien.
                () -> verify(marks).save(any(RecommendationBackfillEntity.class)));
    }

    @Test
    @DisplayName("Les propositions déjà enregistrées sont remplies aussi")
    void savedItemsAreFilledToo() {
        CandidateEntity candidate = place("asset-1", null);
        AdventurePlanItemEntity item = new AdventurePlanItemEntity();
        item.setSourceId("catalog:asset-1");
        when(candidates.findPlaceCandidatesWithoutExternalId(any(Pageable.class))).thenAnswer(invocation ->
                candidate.getExternalId() == null ? List.of(candidate) : List.of());
        when(items.findBySourceIdAndExternalIdIsNull("catalog:asset-1")).thenReturn(List.of(item));

        backfill(Map.of("asset-1", "place-7")).backfillOnce();

        // Un planning sauvegarde garde sa COPIE : sans cela il resterait non
        // touchable meme une fois le candidat rattrape.
        assertEquals("place-7", item.getExternalId());
    }

    @Test
    @DisplayName("Une marque déjà posée empêche de rejouer")
    void anexistingMarkPreventsReplay() {
        when(marks.existsById(AdventureExternalIdBackfill.RUN_ID)).thenReturn(true);

        assertAll(
                () -> assertEquals(0, backfill(Map.of()).backfillOnce()),
                () -> verify(candidates, never()).findPlaceCandidatesWithoutExternalId(any(Pageable.class)),
                () -> verify(marks, never()).save(any(RecommendationBackfillEntity.class)));
    }

    /**
     * Sans jeton de service, le rattrapage RENONCE sans marquer.
     *
     * <p>La route interne refuserait. Ne pas marquer est ce qui permet au
     * reessai, puis au demarrage suivant, de reprendre le travail.</p>
     */
    @Test
    @DisplayName("Sans jeton de service, rien n'est marqué")
    void withoutAnInternalTokenNothingIsMarked() {
        AdventureExternalIdBackfill sansJeton =
                new AdventureExternalIdBackfill(candidates, items, marks, "http://catalog", "  ");

        assertAll(
                () -> assertEquals(0, sansJeton.backfillOnce()),
                () -> verify(marks, never()).save(any(RecommendationBackfillEntity.class)));
    }

    /**
     * Un echec ne fait pas tomber le demarrage, et le reessai est PROGRAMME.
     *
     * <p>C'est la lecon de l'incident du 27/12 sur discovery : une reponse coupee
     * avait laisse six documents sans identifiant jusqu'au deploiement suivant,
     * parce que le rattrapage se contentait de journaliser.</p>
     */
    @Test
    @DisplayName("Un échec programme un réessai au lieu de bloquer le démarrage")
    void afailureSchedulesARetry() {
        List<String> raisons = new ArrayList<>();
        when(marks.existsById(AdventureExternalIdBackfill.RUN_ID)).thenReturn(false);
        when(candidates.findPlaceCandidatesWithoutExternalId(any(Pageable.class)))
                .thenThrow(new IllegalStateException("catalog muet"));
        AdventureExternalIdBackfill enPanne =
                new AdventureExternalIdBackfill(candidates, items, marks, "http://catalog", "jeton") {
                    @Override
                    void scheduleRetry(int attempt, String reason) {
                        raisons.add(reason);
                    }
                };

        enPanne.run(null);

        assertAll(
                () -> assertEquals(1, raisons.size()),
                () -> assertEquals("IllegalStateException", raisons.get(0)),
                () -> verify(marks, never()).save(any(RecommendationBackfillEntity.class)));
    }

    /** Les paliers d'attente sont croissants, et ne renoncent jamais. */
    @Test
    @DisplayName("Les paliers d'attente croissent et ne renoncent pas")
    void theretryLaddersGrowAndNeverGiveUp() {
        int[] minutes = AdventureExternalIdBackfill.RETRY_MINUTES;

        assertAll(
                () -> assertTrue(minutes.length >= 3, "au moins trois paliers"),
                () -> assertEquals(1, minutes[0], "le premier essai suit de pres"),
                () -> assertTrue(minutes[minutes.length - 1] >= 15, "le dernier palier espace"),
                () -> assertTrue(java.util.stream.IntStream.range(1, minutes.length)
                        .allMatch(index -> minutes[index] >= minutes[index - 1]), "croissants"));
    }

    @Test
    @DisplayName("Seul un source_id du catalogue donne un identifiant d'actif")
    void onlyCatalogSourceIdsYieldAnAssetId() {
        assertAll(
                () -> assertEquals("asset-1", AdventureExternalIdBackfill.assetIdOf("catalog:asset-1")),
                () -> assertNull(AdventureExternalIdBackfill.assetIdOf("event:asset-1")),
                () -> assertNull(AdventureExternalIdBackfill.assetIdOf("catalog:")),
                () -> assertNull(AdventureExternalIdBackfill.assetIdOf("catalog:   ")),
                () -> assertNull(AdventureExternalIdBackfill.assetIdOf(null)));
    }
}
