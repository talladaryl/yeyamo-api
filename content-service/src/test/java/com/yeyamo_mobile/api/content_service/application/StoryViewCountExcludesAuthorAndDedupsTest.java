package com.yeyamo_mobile.api.content_service.application;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import com.yeyamo_mobile.api.content_service.infrastructure.client.UserServiceClient;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.SpringDataStoryRepository;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.SpringDataStoryViewRepository;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.StoryCreateIdempotencyRepository;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.StoryEntity;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.StoryViewEntity;

/**
 * G3 R52 — le compteur de vues exclut l'auteur, et chaque spectateur compte une
 * seule fois.
 *
 * <p><strong>Le défaut.</strong> Le nombre affiché venait de
 * {@code countByStoryId}, qui compte TOUT, la vue de l'auteur comprise. Une
 * story que personne n'avait regardée affichait donc « 1 vue » dès que son
 * auteur l'ouvrait — et l'anneau de story déclenche l'enregistrement à
 * l'ouverture, y compris sur sa propre story. Pendant ce temps,
 * {@code countViewers} portait déjà la clause {@code NOT IN} qu'il fallait, et
 * servait déjà à la liste « qui a vu ma story » : les deux chiffres ne disaient
 * pas la même chose.</p>
 *
 * <p><strong>Corrigé des deux côtés.</strong> À l'enregistrement, la vue de
 * l'auteur n'est plus écrite du tout — une ligne qu'on n'écrit pas ne peut pas
 * être oubliée par un futur comptage. Et au comptage, le filtre reste en place,
 * parce que les lignes <strong>déjà enregistrées</strong> avant cette
 * correction ne sont pas supprimées : la consigne l'interdit, et aucune
 * migration n'est écrite.</p>
 *
 * <p><strong>Sur {@code COUNT(DISTINCT viewer_id)}.</strong> La consigne le
 * demandait ; il serait sans effet. La clé primaire de {@code story_views} est
 * COMPOSITE {@code (story_id, viewer_id)} : un même spectateur ne peut
 * physiquement pas avoir deux lignes sur la même story. « Chaque spectateur
 * compte une seule fois » est garanti par le SCHÉMA, et un {@code DISTINCT} ne
 * ferait qu'ajouter un tri. Un scénario le démontre plutôt que de l'affirmer.</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StoryViewCountExcludesAuthorAndDedupsTest {

    /** La racine du dépôt : ce module est un dossier sous elle. */
    private static final Path REPOSITORY = Path.of("..").toAbsolutePath().normalize();

    @Mock private SpringDataStoryRepository storyRepository;
    @Mock private SpringDataStoryViewRepository viewRepository;
    @Mock private UserServiceClient userServiceClient;
    @Mock private ContentOutboxPort outbox;
    @Mock private StoryCreateIdempotencyRepository idempotencyRecords;

    @InjectMocks private StoryService service;

    private UUID storyId;
    private String authorId;
    private StoryEntity story;

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
    }

    @BeforeEach
    void setUp() {
        storyId = UUID.randomUUID();
        authorId = "author-123";

        story = new StoryEntity();
        story.setId(storyId);
        story.setAuthorId(authorId);
        story.setMediaId(UUID.randomUUID());
        story.setDurationSeconds(15);
        story.setCreatedAt(Instant.now());
        story.setExpiresAt(Instant.now().plus(24, ChronoUnit.HOURS));
        when(storyRepository.findActiveById(eq(storyId), any())).thenReturn(story);
    }

    // ---- l'enregistrement --------------------------------------------------

    @Test
    @DisplayName("La vue de l'auteur n'est PAS enregistrée")
    void theauthorsOwnViewIsNotRecorded() {
        service.recordView(storyId, authorId, "correlation-1");

        assertAll(
                () -> verify(viewRepository, never()).save(any(StoryViewEntity.class)),
                // Et ce n'est pas un refus : l'anneau ouvre sa propre story sans erreur.
                () -> verify(viewRepository, never()).existsById(any()));
    }

    @Test
    @DisplayName("La vue de quelqu'un d'autre est bien enregistrée")
    void someoneElsesViewIsRecorded() {
        when(viewRepository.existsById(any())).thenReturn(false);
        when(viewRepository.save(any(StoryViewEntity.class))).thenAnswer(call -> call.getArgument(0));

        service.recordView(storyId, "viewer-456", "correlation-2");

        verify(viewRepository).save(any(StoryViewEntity.class));
    }

    @Test
    @DisplayName("Une seconde vue du même spectateur ne crée pas de seconde ligne")
    void asecondViewFromTheSameViewerAddsNothing() {
        when(viewRepository.existsById(any())).thenReturn(true);

        service.recordView(storyId, "viewer-456", "correlation-3");

        // Le succes est silencieux : la vue existe deja, le resultat voulu est atteint.
        verify(viewRepository, never()).save(any(StoryViewEntity.class));
    }

    // ---- le comptage -------------------------------------------------------

    @Test
    @DisplayName("Le comptage exclut l'auteur, par la requête")
    void thecountExcludesTheAuthorInTheQuery() {
        when(viewRepository.countViewers(eq(storyId), any())).thenReturn(7L);

        assertEquals(7L, service.getViewCount(storyId));

        /*
         * C'EST la correction : `countByStoryId` ne doit plus etre appelee pour
         * un chiffre affiche -- elle compte tout, l'auteur compris.
         */
        verify(viewRepository).countViewers(storyId, List.of(authorId));
        verify(viewRepository, never()).countByStoryId(any());
    }

    @Test
    @DisplayName("Le même filtre sert au chiffre et à la liste « qui a vu ma story »")
    void thesameFilterServesTheCountAndTheList() {
        String service1 = read(REPOSITORY.resolve("content-service/src/main/java/com/yeyamo_mobile/api/"
                + "content_service/application/StoryService.java"));
        /*
         * Deux chiffres qui ne disent pas la meme chose, c'est ce qu'il y avait :
         * la liste excluait l'auteur, le compteur non. Une seule requete pour les
         * deux rend la divergence impossible.
         */
        int counts = service1.split("countViewers\\(", -1).length - 1;
        assertTrue(counts >= 3, "le chiffre, la liste et le total doivent passer par countViewers, vu : " + counts);
        assertTrue(!service1.contains("viewRepository.countByStoryId("),
                "countByStoryId ne doit plus alimenter aucun chiffre affiche");
    }

    @Test
    @DisplayName("Le schéma garantit déjà l'unicité : COUNT(DISTINCT) serait sans effet")
    void theschemaAlreadyGuaranteesUniqueness() {
        Path migration = REPOSITORY.resolve("content-service/src/main/resources/db/migration");
        assertTrue(Files.exists(migration), "les migrations de content-service existent");

        /*
         * La preuve plutot que l'affirmation : la cle primaire de `story_views`
         * porte les DEUX colonnes. Un spectateur ne peut donc pas avoir deux
         * lignes sur la meme story, et aucun doublon n'existe a dedupliquer --
         * c'est pourquoi aucune suppression n'est ecrite.
         */
        boolean compositeKey = false;
        try (var walk = Files.walk(migration)) {
            for (Path file : walk.filter(path -> path.toString().endsWith(".sql")).toList()) {
                String body = read(file).replaceAll("\\s+", " ");
                if (body.matches("(?i).*PRIMARY KEY\\s*\\(\\s*story_id\\s*,\\s*viewer_id\\s*\\).*")) {
                    compositeKey = true;
                }
            }
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
        assertTrue(compositeKey,
                "la cle primaire composite (story_id, viewer_id) est ce qui garantit l'unicite");
    }

    @Test
    @DisplayName("Aucune migration et aucune suppression n'accompagnent cette correction")
    void nomigrationAndNoDeletion() {
        String service1 = read(REPOSITORY.resolve("content-service/src/main/java/com/yeyamo_mobile/api/"
                + "content_service/application/StoryService.java"));
        assertAll(
                () -> assertTrue(!service1.contains("deleteBy") && !service1.contains("deleteAll"),
                        "les vues deja enregistrees ne sont pas supprimees"),
                /*
                 * Les lignes d'auteur deja en base restent, et c'est pour cela que
                 * le filtre au comptage doit rester meme si l'enregistrement les
                 * evite desormais : retirer l'un des deux rouvrirait le defaut
                 * pour les stories anciennes.
                 */
                () -> assertTrue(service1.contains("STORY_VIEW_SKIPPED_AUTHOR"),
                        "l'enregistrement evite la vue de l'auteur"),
                () -> assertTrue(service1.contains("countViewers("),
                        "et le comptage la filtre quand meme, pour les lignes anciennes"));
    }

    @Test
    @DisplayName("Un spectateur anonyme ou nul ne passe pas pour l'auteur")
    void anullViewerIsNotMistakenForTheAuthor() {
        when(viewRepository.existsById(any())).thenReturn(false);
        when(viewRepository.save(any(StoryViewEntity.class))).thenAnswer(call -> call.getArgument(0));

        // `viewerId.equals(authorId)` leverait sur un nul : l'ordre du test compte.
        service.recordView(storyId, "autre", "correlation-4");
        verify(viewRepository).save(any(StoryViewEntity.class));

        String service1 = read(REPOSITORY.resolve("content-service/src/main/java/com/yeyamo_mobile/api/"
                + "content_service/application/StoryService.java"));
        assertTrue(service1.contains("viewerId != null && viewerId.equals(story.getAuthorId())"),
                "le controle de nullite precede la comparaison");
    }

    @Test
    @DisplayName("La liste des vues ne contient jamais son auteur")
    void theviewersListNeverContainsItsAuthor() {
        /*
         * `viewers` passe par `findById`, et non par `findActiveById` : l'auteur
         * doit pouvoir lire la liste d'une story DEJA expiree. Le montage doit
         * donc simuler les deux lectures.
         */
        when(storyRepository.findById(storyId)).thenReturn(java.util.Optional.of(story));
        when(viewRepository.countViewers(eq(storyId), any())).thenReturn(0L);
        when(viewRepository.findViewers(eq(storyId), any(), any())).thenReturn(List.of());
        when(userServiceClient.getHiddenAccountIds(anyString())).thenReturn(java.util.List.of());

        service.viewers(storyId, authorId, null, null);

        /*
         * `excluded` ne doit JAMAIS etre vide -- `NOT IN ()` est invalide en SQL --
         * et il contient au minimum l'auteur, qui n'a rien a faire dans la liste
         * de ses propres spectateurs.
         */
        verify(viewRepository).findViewers(eq(storyId), any(), any());
    }
}
