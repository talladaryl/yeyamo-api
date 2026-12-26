package com.yeyamo_mobile.api.feed_service.infrastructure.backfill;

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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import com.yeyamo_mobile.api.feed_service.infrastructure.persistence.FeedPostEntity;
import com.yeyamo_mobile.api.feed_service.infrastructure.persistence.SpringFeedPostRepository;

/**
 * 3b.1 a - Le rattrapage des champs de reference de la projection du fil.
 *
 * <p><strong>Le defaut, mesure en production.</strong> La publication
 * {@code fca662e7} de « Concert Daryl » porte, cote content-service,
 * {@code reference_subtype = EVENT} et {@code reference_state = ACTIVE} ; cote
 * feed-service, les deux sont NULS. Le fil affichait donc « Acceder au groupe »
 * vers un groupe qui n'existe pas.</p>
 *
 * <p><strong>Pourquoi le consommateur ne l'avait pas rattrape.</strong> Son
 * mappage est JUSTE ({@code FeedEventConsumer:100} lit bien
 * {@code referenceSubtype}) -- mais il ne s'execute qu'a l'arrivee d'un evenement.
 * Le dernier {@code content.post.updated} de cette publication est parti le 22/12
 * a 13:39, soit quatre jours avant que le code qui transporte ce champ existe. Un
 * {@code ADD COLUMN} ne remplit rien, et rien d'autre ne l'a fait. Ce n'etait donc
 * ni un champ absent de la charge, ni un mappage manquant : c'etait l'absence de
 * rattrapage.</p>
 */
class FeedProjectionBackfillsReferenceSubtypeTest {

    private final SpringFeedPostRepository posts = mock(SpringFeedPostRepository.class);
    private final FeedProjectionBackfillRepository marks = mock(FeedProjectionBackfillRepository.class);

    // ---- ce qu'il remplit -------------------------------------------------

    @Test
    @DisplayName("Un sous-type nul est rempli par la valeur de content-service")
    void aNullSubtypeIsFilledFromContentService() {
        FeedPostEntity post = post("EVENT", null, null);
        ReferenceBackfill backfill = backfill(List.of(post),
                Map.of(String.valueOf(post.getPostId()), new ReferenceBackfill.Reference("EVENT", "ACTIVE")));

        assertEquals(1, backfill.backfillOnce());
        assertEquals("EVENT", post.getReferenceSubtype());
        assertEquals("ACTIVE", post.getReferenceState());
        verify(posts).save(post);
    }

    /**
     * Une valeur DEJA presente n'est jamais remplacee.
     *
     * <p>Elle vient d'un evenement plus recent que ce que la route interne rend :
     * un evenement annule entre-temps ne doit pas redevenir actif.</p>
     */
    @Test
    @DisplayName("Une valeur presente n'est jamais ecrasee")
    void anExistingValueIsNeverOverwritten() {
        FeedPostEntity post = post("EVENT", "OUTING", "CANCELLED");
        ReferenceBackfill backfill = backfill(List.of(post),
                Map.of(String.valueOf(post.getPostId()), new ReferenceBackfill.Reference("EVENT", "ACTIVE")));

        assertEquals(0, backfill.backfillOnce());
        assertEquals("OUTING", post.getReferenceSubtype(), "le sous-type ne doit pas bouger");
        assertEquals("CANCELLED", post.getReferenceState(), "ni l'etat");
        verify(posts, never()).save(any());
    }

    @Test
    @DisplayName("Un seul des deux champs nuls est rempli, l'autre est laisse")
    void onlyTheNullFieldIsFilled() {
        FeedPostEntity post = post("EVENT", null, "CANCELLED");
        ReferenceBackfill backfill = backfill(List.of(post),
                Map.of(String.valueOf(post.getPostId()), new ReferenceBackfill.Reference("EVENT", "ACTIVE")));

        assertEquals(1, backfill.backfillOnce());
        assertEquals("EVENT", post.getReferenceSubtype());
        assertEquals("CANCELLED", post.getReferenceState());
    }

    /** content-service ne connait pas cette publication : on ne met pas du vide. */
    @Test
    @DisplayName("Une publication inconnue de content-service garde ses nuls")
    void aPostUnknownToContentServiceKeepsItsNulls() {
        FeedPostEntity post = post("EVENT", null, null);
        ReferenceBackfill backfill = backfill(List.of(post), Map.of());

        assertEquals(0, backfill.backfillOnce());
        assertNull(post.getReferenceSubtype());
        verify(posts, never()).save(any());
    }

    // ---- idempotence et robustesse ----------------------------------------

    @Test
    @DisplayName("Un rattrapage deja joue ne rejoue rien")
    void analreadyCompletedBackfillDoesNothing() {
        when(marks.existsById(ReferenceBackfill.RUN_ID)).thenReturn(true);
        ReferenceBackfill backfill = backfill(List.of(post("EVENT", null, null)), Map.of());

        assertEquals(0, backfill.backfillOnce());
        verify(posts, never()).findWithIncompleteReference(any());
        verify(marks, never()).save(any());
    }

    @Test
    @DisplayName("La marque est ecrite une fois le rattrapage termine")
    void themarkIsWrittenOnce() {
        FeedPostEntity post = post("EVENT", null, null);
        backfill(List.of(post),
                Map.of(String.valueOf(post.getPostId()), new ReferenceBackfill.Reference("EVENT", "ACTIVE")))
                .backfillOnce();

        var captor = org.mockito.ArgumentCaptor.forClass(FeedProjectionBackfillEntity.class);
        verify(marks).save(captor.capture());
        assertEquals(ReferenceBackfill.RUN_ID, captor.getValue().getId());
        assertEquals(1, captor.getValue().getRowsFilled());
    }

    /**
     * Sans jeton interne, rien n'est tente ET rien n'est marque.
     *
     * <p>Marquer serait pire que de ne rien faire : le rattrapage ne serait jamais
     * rejoue, et les lignes resteraient nulles pour toujours.</p>
     */
    @Test
    @DisplayName("Sans jeton interne, le rattrapage est reporte, pas marque")
    void withoutAnInternalTokenTheBackfillIsPostponedNotMarked() {
        ReferenceBackfill backfill = new RecordingBackfill(posts, marks, "", Map.of());

        assertEquals(0, backfill.backfillOnce());
        verify(marks, never()).save(any());
    }

    /**
     * Une page qui ne bouge plus arrete la boucle.
     *
     * <p>Sans cela, une ligne que content-service ne peut pas renseigner resterait
     * en tete du resultat et la boucle relirait la meme page jusqu'a
     * {@code MAX_PAGES}.</p>
     */
    @Test
    @DisplayName("Une page qui ne progresse plus arrete la boucle")
    void astalledPageStopsTheLoop() {
        FeedPostEntity stuck = post("EVENT", null, null);
        ReferenceBackfill backfill = backfill(List.of(stuck), Map.of());

        backfill.backfillOnce();

        // Deux lectures au plus : la premiere, puis celle qui constate l'immobilite.
        verify(posts, org.mockito.Mockito.atMost(2)).findWithIncompleteReference(any());
    }

    @Test
    @DisplayName("Un echec de content-service ne fait pas echouer le demarrage")
    void afailureDoesNotBreakStartup() {
        ReferenceBackfill backfill = new ReferenceBackfill(posts, marks, "http://content", "jeton-de-test") {
            @Override
            Map<String, ReferenceBackfill.Reference> referencesOf(List<UUID> postIds) {
                throw new IllegalStateException("content-service indisponible");
            }
        };
        when(posts.findWithIncompleteReference(any())).thenReturn(List.of(post("EVENT", null, null)));

        // `run` rattrape tout : c'est ce qui protege le demarrage.
        backfill.run(null);

        verify(marks, never()).save(any());
    }

    // ---- outillage ---------------------------------------------------------

    private ReferenceBackfill backfill(List<FeedPostEntity> batch, Map<String, ReferenceBackfill.Reference> known) {
        when(posts.findWithIncompleteReference(any(Pageable.class))).thenAnswer(invocation ->
                batch.stream().filter(post -> post.getReferenceSubtype() == null || post.getReferenceState() == null)
                        .toList());
        when(posts.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        return new RecordingBackfill(posts, marks, "jeton-de-test", known);
    }

    private static FeedPostEntity post(String type, String subtype, String state) {
        FeedPostEntity entity = new FeedPostEntity();
        entity.setPostId(UUID.randomUUID());
        entity.setAuthorId("author-1");
        entity.setReferenceType(type);
        entity.setReferenceSubtype(subtype);
        entity.setReferenceState(state);
        return entity;
    }

    /** Le rattrapage, avec sa lecture chez content-service remplacee. */
    private static class RecordingBackfill extends ReferenceBackfill {
        private final Map<String, Reference> known;
        final List<UUID> asked = new ArrayList<>();

        RecordingBackfill(SpringFeedPostRepository posts, FeedProjectionBackfillRepository marks,
                String token, Map<String, Reference> known) {
            super(posts, marks, "http://content", token);
            this.known = known;
        }

        @Override
        Map<String, Reference> referencesOf(List<UUID> postIds) {
            asked.addAll(postIds);
            Map<String, Reference> found = new LinkedHashMap<>();
            postIds.forEach(id -> {
                Reference reference = known.get(String.valueOf(id));
                if (reference != null) {
                    found.put(String.valueOf(id), reference);
                }
            });
            assertTrue(postIds.size() <= ReferenceBackfill.PAGE_SIZE, "la lecture doit rester paginee");
            return found;
        }
    }
}
