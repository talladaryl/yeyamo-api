package com.yeyamo_mobile.api.content_service.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.content_service.domain.model.PostReferenceType;

/**
 * Ou se trouve le titre, service par service (C6c L2).
 *
 * <p>Chaque charge utile de ce fichier reprend la FORME REELLE de la reponse du
 * service concerne, releve dans son DTO. C'est le seul endroit ou ces noms de
 * champs sont ecrits : s'ils changent, ce test tombe ici plutot que de laisser
 * une carte sans titre en production.</p>
 */
class ReferenceTitleExtractionTests {

    @Test
    @DisplayName("Un lieu porte son titre dans `name` (PlaceResponse)")
    void placeTitleComesFromName() {
        Map<String, Object> place = Map.of("id", "p-1", "name", "Chutes de la Lobé", "categoryName", "Nature");

        assertThat(ReferenceVisibilityClient.titleOf(PostReferenceType.PLACE, place))
                .isEqualTo("Chutes de la Lobé");
    }

    @Test
    @DisplayName("Un événement et un défi portent le leur dans `title`")
    void eventAndChallengeTitlesComeFromTitle() {
        assertThat(ReferenceVisibilityClient.titleOf(PostReferenceType.EVENT,
                Map.of("id", "e-1", "title", "Soirée Makossa", "locationName", "Bonanjo")))
                .isEqualTo("Soirée Makossa");
        assertThat(ReferenceVisibilityClient.titleOf(PostReferenceType.CULTURE_CHALLENGE,
                Map.of("id", "d-1", "title", "Sept jours de proverbes")))
                .isEqualTo("Sept jours de proverbes");
    }

    @Test
    @DisplayName("Une leçon de langue l'imbrique sous `lesson` (LessonDetail)")
    void lessonTitleIsNested() {
        Map<String, Object> lesson = Map.of(
                "lesson", Map.of("id", "l-1", "title", "Saluer en douala", "difficulty", 1),
                "items", java.util.List.of(),
                "exercises", java.util.List.of());

        assertThat(ReferenceVisibilityClient.titleOf(PostReferenceType.LANGUAGE_LESSON, lesson))
                .isEqualTo("Saluer en douala");
    }

    /**
     * {@code ContentResponse} -- les proverbes et les recettes -- n'expose ni
     * {@code title} ni {@code name} : les titres humains vivent dans ses
     * traductions. {@code slug} est son seul libelle stable.
     */
    @Test
    @DisplayName("Un contenu culturel retombe sur son `slug`")
    void cultureContentFallsBackToSlug() {
        Map<String, Object> content = Map.of("id", "c-1", "type", "RECIPE", "slug", "ndole-de-ma-grand-mere");

        assertThat(ReferenceVisibilityClient.titleOf(PostReferenceType.CULTURE_CONTENT, content))
                .isEqualTo("ndole-de-ma-grand-mere");
    }

    @Test
    @DisplayName("Un artisan porte son nom d'affichage")
    void artisanTitleComesFromDisplayName() {
        assertThat(ReferenceVisibilityClient.titleOf(PostReferenceType.ARTISAN,
                Map.of("partnerId", "a-1", "displayName", "Atelier Mboa")))
                .isEqualTo("Atelier Mboa");
    }

    @Test
    @DisplayName("Rien d'inventé : un champ absent, vide ou non textuel rend null")
    void nothingIsInvented() {
        assertThat(ReferenceVisibilityClient.titleOf(PostReferenceType.PLACE, Map.of("id", "p-1"))).isNull();
        assertThat(ReferenceVisibilityClient.titleOf(PostReferenceType.EVENT, Map.of("title", "   "))).isNull();
        assertThat(ReferenceVisibilityClient.titleOf(PostReferenceType.EVENT, Map.of("title", 42))).isNull();
        assertThat(ReferenceVisibilityClient.titleOf(PostReferenceType.PLACE, null)).isNull();
        assertThat(ReferenceVisibilityClient.titleOf(PostReferenceType.NONE, Map.of("name", "x"))).isNull();
    }

    @Test
    @DisplayName("Le titre est rendu sans ses espaces de bord")
    void theTitleIsTrimmed() {
        assertThat(ReferenceVisibilityClient.titleOf(PostReferenceType.PLACE, Map.of("name", "  Lobé  ")))
                .isEqualTo("Lobé");
    }
}
