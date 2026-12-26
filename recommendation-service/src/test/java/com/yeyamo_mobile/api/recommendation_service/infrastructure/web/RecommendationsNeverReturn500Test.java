package com.yeyamo_mobile.api.recommendation_service.infrastructure.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import com.yeyamo_mobile.api.recommendation_service.application.RecommendationPage;
import com.yeyamo_mobile.api.recommendation_service.application.RecommendationQueryService;

/**
 * 3b.1 f - La route des recommandations ne rend jamais 500.
 *
 * <p><strong>La cause mesuree.</strong> Le journal Expo du 26/12 porte trois fois
 * {@code HTTP_ERROR {"status":500,"method":"GET","path":"/recommendations"}}.
 * {@code PreferenceEntity} declare trois {@code @ElementCollection} --
 * {@code contentCountries}, {@code contentLanguages}, {@code interestCodes} -- et
 * {@code @ElementCollection} est {@code LAZY} par defaut ;
 * {@code JpaRecommendationProjectionAdapter.profile} n'avait AUCUNE transaction.
 * L'entite etait donc detachee quand ses collections etaient lues, d'ou
 * {@code LazyInitializationException} et 500.</p>
 *
 * <p><strong>Ce n'est pas la NPE de H1.</strong> Celle-ci venait de
 * {@code ExceptionTranslationFilter}, dans la chaine de securite, avant le
 * controleur. Ici le controleur est atteint et l'authentification est valide : la
 * rupture est a la lecture de la base.</p>
 *
 * <p>Deux garanties verifiees : la transaction est posee (la cause), et un echec
 * imprevu rend une page VIDE plutot qu'un 500 (la garantie, pour la panne
 * suivante).</p>
 */
class RecommendationsNeverReturn500Test {

    private final RecommendationQueryService service = mock(RecommendationQueryService.class);
    private final RecommendationController controller = new RecommendationController(service);
    private final Authentication auth = new UsernamePasswordAuthenticationToken("4", null, List.of());

    @Test
    @DisplayName("Un echec de la base rend une page vide, jamais une 500")
    void adatabaseFailureReturnsAnEmptyPageNotA500() {
        org.mockito.Mockito.doThrow(new org.hibernate.LazyInitializationException("collection non initialisee"))
                .when(service).recommend(anyString(), any(), anyInt(), anyInt(), any());

        RecommendationPage page = controller.recommendations(auth, null, null, null, null, 0, 20, null);

        assertNotNull(page, "une page, pas une exception");
        assertTrue(page.items().isEmpty());
        assertEquals(0, page.page());
        assertEquals(20, page.size());
        assertEquals(false, page.hasNext());
    }

    @Test
    @DisplayName("N'importe quel echec imprevu se replie de la meme facon")
    void anyUnexpectedFailureDegradesTheSameWay() {
        for (RuntimeException failure : List.of(
                new IllegalStateException("cache indisponible"),
                new NullPointerException(),
                new org.springframework.dao.DataAccessResourceFailureException("base injoignable"))) {
            /*
             * `doThrow` et non `when(...).thenThrow(...)` : la seconde forme
             * APPELLE la methode pour la piéger, et le piège precedent leve alors
             * avant meme que le nouveau soit pose. C'est ce qui a rendu ce test
             * rouge a sa premiere ecriture.
             */
            org.mockito.Mockito.doThrow(failure).when(service)
                    .recommend(anyString(), any(), anyInt(), anyInt(), any());

            RecommendationPage page = controller.recommendations(auth, null, null, null, null, 0, 20, null);

            assertTrue(page.items().isEmpty(), failure.getClass().getSimpleName());
        }
    }

    /** La page de repli respecte les memes bornes que la vraie. */
    @Test
    @DisplayName("Le repli borne la page et la taille comme la vraie reponse")
    void thefallbackBoundsPageAndSize() {
        org.mockito.Mockito.doThrow(new IllegalStateException("panne")).when(service)
                .recommend(anyString(), any(), anyInt(), anyInt(), any());

        assertEquals(0, controller.recommendations(auth, null, null, null, null, -5, 20, null).page());
        assertEquals(50, controller.recommendations(auth, null, null, null, null, 0, 999, null).size());
        assertEquals(1, controller.recommendations(auth, null, null, null, null, 0, 0, null).size());
    }

    @Test
    @DisplayName("Une reponse normale n'est pas touchee")
    void anormalResponseIsUntouched() {
        RecommendationPage expected = new RecommendationPage(0, 20, false, List.of(), Instant.now());
        when(service.recommend(anyString(), any(), anyInt(), anyInt(), any())).thenReturn(expected);

        assertEquals(expected, controller.recommendations(auth, null, null, null, null, 0, 20, null));
    }

    /**
     * La CAUSE, et non seulement son symptome : la transaction est bien posee.
     *
     * <p>Sans elle, le repli masquerait le defaut au lieu de le corriger -- la
     * page serait vide a chaque appel, et personne ne verrait de recommandations.</p>
     */
    @Test
    @DisplayName("La lecture du profil se fait dans une transaction")
    void theProfileReadRunsInATransaction() throws Exception {
        var method = Class.forName("com.yeyamo_mobile.api.recommendation_service.infrastructure"
                        + ".persistence.JpaRecommendationProjectionAdapter")
                .getDeclaredMethod("profile", String.class);

        assertNotNull(method.getAnnotation(org.springframework.transaction.annotation.Transactional.class),
                "profile() lit trois collections LAZY : sans transaction, elles levent");
        assertTrue(method.getAnnotation(org.springframework.transaction.annotation.Transactional.class).readOnly(),
                "cette methode ne fait que lire");
    }

    /** Le journal ne porte jamais le message d'une exception. */
    @Test
    @DisplayName("Le journal du repli ne porte que la classe de l'echec")
    void thedegradedLogCarriesOnlyTheFailureClass() throws Exception {
        String source = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/com/yeyamo_mobile/api/recommendation_service/infrastructure/web",
                "RecommendationController.java"));
        assertTrue(source.contains("failure.getClass().getSimpleName()"));
        assertTrue(!source.contains("failure.getMessage()"),
            "un message d'exception peut contenir une requete, donc des donnees");
    }
}
