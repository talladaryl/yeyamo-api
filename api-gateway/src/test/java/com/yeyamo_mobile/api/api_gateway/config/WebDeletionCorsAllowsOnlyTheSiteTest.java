package com.yeyamo_mobile.api.api_gateway.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

/**
 * W.2 - le site peut appeler les deux routes de suppression, et rien d'autre.
 *
 * <p><strong>Pourquoi cette ouverture est necessaire.</strong> La page
 * {@code https://yeyamo.com/suppression-compte} appelle
 * {@code https://api.yeyamo.com} : deux origines differentes, donc un appel
 * inter-origines, que le navigateur refuse sans en-tete CORS. Sans cette
 * configuration, le formulaire exige par Google Play ne peut pas fonctionner.</p>
 *
 * <p><strong>Pourquoi elle doit rester etroite.</strong> La configuration
 * generale de la passerelle autorise six methodes ET les identifiants
 * ({@code allowCredentials(true)}). L'etendre a l'origine du site aurait donne a
 * une page web le droit d'appeler l'inscription, la connexion, le mot de passe
 * oublie et toutes les routes authentifiees, cookies compris. Ce test verifie les
 * trois fermetures : seules ces deux routes, seule cette origine, seul POST.</p>
 *
 * <p>Le test porte sur le BEAN, pas sur un contexte Spring : c'est ce qui permet
 * de verifier l'ORDRE des enregistrements, qui est le point le plus facile a
 * casser -- {@code UrlBasedCorsConfigurationSource} rend la premiere
 * configuration dont le motif correspond.</p>
 */
class WebDeletionCorsAllowsOnlyTheSiteTest {

    private static final String SITE = "https://yeyamo.com";
    private static final String REQUEST_PATH = "/api/v1/auth/account/deletion/web/request";
    private static final String CONFIRM_PATH = "/api/v1/auth/account/deletion/web/confirm";

    /** La passerelle telle qu'elle tourne en production : aucune origine generale. */
    private final CorsConfigurationSource source =
            new SecurityConfig().corsConfigurationSource("", SITE);

    @Test
    @DisplayName("l'origine du site est acceptee sur les deux routes, en POST")
    void theSiteOriginIsAcceptedOnBothRoutes() {
        for (String path : List.of(REQUEST_PATH, CONFIRM_PATH)) {
            CorsConfiguration configuration = configurationFor(path);
            assertNotNull(configuration, path + " n'a aucune configuration CORS");
            assertEquals(SITE, configuration.checkOrigin(SITE),
                    path + " refuse l'origine du site");
            assertNotNull(configuration.checkHttpMethod(org.springframework.http.HttpMethod.POST),
                    path + " refuse POST");
        }
    }

    /**
     * La requete prealable doit passer : sans elle, le POST n'a jamais lieu.
     *
     * <p>Le navigateur envoie OPTIONS avant tout POST portant
     * {@code Content-Type: application/json}, parce que ce type n'est pas simple.</p>
     */
    @Test
    @DisplayName("la requete prealable OPTIONS est acceptee, avec l'en-tete du formulaire")
    void thePreflightIsAccepted() {
        CorsConfiguration configuration = configurationFor(REQUEST_PATH);

        assertNotNull(configuration.checkHttpMethod(org.springframework.http.HttpMethod.OPTIONS),
                "OPTIONS doit etre accepte, sinon aucun POST ne part");
        assertEquals(List.of("Content-Type"), configuration.checkHeaders(List.of("Content-Type")),
                "l'en-tete du formulaire doit etre accepte");
    }

    /**
     * Aucune autre methode. Ces routes n'ont ni GET ni DELETE.
     */
    @Test
    @DisplayName("aucune autre methode n'est acceptee sur ces deux routes")
    void noOtherMethodIsAccepted() {
        CorsConfiguration configuration = configurationFor(CONFIRM_PATH);

        for (org.springframework.http.HttpMethod method : List.of(
                org.springframework.http.HttpMethod.GET,
                org.springframework.http.HttpMethod.PUT,
                org.springframework.http.HttpMethod.PATCH,
                org.springframework.http.HttpMethod.DELETE)) {
            assertNull(configuration.checkHttpMethod(method),
                    method + " ne doit pas etre accepte sur une route de suppression");
        }
    }

    @Test
    @DisplayName("aucune autre origine n'est acceptee sur ces deux routes")
    void noOtherOriginIsAcceptedOnTheseRoutes() {
        CorsConfiguration configuration = configurationFor(REQUEST_PATH);

        for (String hostile : List.of(
                "https://yeyamo.com.attaquant.test",   // suffixe : le piege classique
                "https://evil.test",
                "http://yeyamo.com",                   // en clair, pas en HTTPS
                "https://admin.yeyamo.com",
                "https://api.yeyamo.com",
                "null")) {
            assertNull(configuration.checkOrigin(hostile),
                    hostile + " ne doit pas etre accepte");
        }
    }

    /**
     * L'origine du site n'ouvre RIEN d'autre.
     *
     * <p>C'est la fermeture qui compte le plus : la configuration generale est
     * vide en production, donc ces routes-la refusent toute origine. Si quelqu'un
     * remplissait un jour {@code CORS_ALLOWED_ORIGINS}, ce test resterait vrai --
     * il interroge la configuration ETROITE, qui ne couvre pas ces chemins.</p>
     */
    @Test
    @DisplayName("l'origine du site est refusee sur toute autre route")
    void theSiteOriginIsRefusedEverywhereElse() {
        for (String path : List.of(
                "/api/v1/auth/login",
                "/api/v1/auth/register",
                "/api/v1/auth/password/forgot",
                "/api/v1/auth/account/deletion/request",   // la route AUTHENTIFIEE
                "/api/v1/auth/account/deletion/confirm",
                "/api/v1/auth/account/reactivate",
                "/api/v1/users/me",
                "/internal/users/social/blocks")) {
            CorsConfiguration configuration = configurationFor(path);
            assertNotNull(configuration, path + " devrait tomber sur la configuration generale");
            assertNull(configuration.checkOrigin(SITE),
                    path + " accepte l'origine du site alors qu'il ne devrait pas");
        }
    }

    /**
     * Pas d'identifiants, et une origine EXACTE.
     *
     * <p>{@code allowCredentials(true)} aurait donne a la page le droit d'envoyer
     * des cookies ; ces routes n'ont pas de session, personne n'en a besoin. Et
     * {@code allowedOriginPatterns} accepte les jokers : sur une route
     * destructrice, une origine exacte est la seule forme defendable.</p>
     */
    @Test
    @DisplayName("les deux routes refusent les identifiants et n'emploient aucun motif")
    void theRoutesRefuseCredentialsAndUseNoPattern() {
        CorsConfiguration configuration = configurationFor(REQUEST_PATH);

        assertFalse(Boolean.TRUE.equals(configuration.getAllowCredentials()),
                "ces routes n'ont pas de session : aucun cookie ne doit partir");
        assertEquals(List.of(SITE), configuration.getAllowedOrigins(),
                "l'origine doit etre exacte");
        assertTrue(configuration.getAllowedOriginPatterns() == null
                        || configuration.getAllowedOriginPatterns().isEmpty(),
                "aucun motif a joker sur une route de suppression");
        assertTrue(configuration.getExposedHeaders() == null
                        || configuration.getExposedHeaders().isEmpty(),
                "aucun en-tete n'a besoin d'etre expose : la page lit le corps");
    }

    /**
     * L'ordre des enregistrements, verifie pour lui-meme.
     *
     * <p>Si {@code /**} etait enregistre en premier, il capterait les deux routes
     * et leur appliquerait la configuration generale. Ce test le detecte en
     * comparant les objets rendus.</p>
     */
    @Test
    @DisplayName("le motif etroit l'emporte sur le motif general")
    void theNarrowPatternWinsOverTheGeneralOne() {
        CorsConfiguration narrow = configurationFor(REQUEST_PATH);
        CorsConfiguration general = configurationFor("/api/v1/auth/login");

        assertEquals(List.of("POST", "OPTIONS"), narrow.getAllowedMethods(),
                "la configuration generale a capte la route de suppression : "
                        + "le motif etroit doit etre enregistre AVANT /**");
        assertTrue(general.getAllowedMethods().contains("GET"),
                "la configuration generale a change de forme");
    }

    private CorsConfiguration configurationFor(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setRequestURI(path);
        return source.getCorsConfiguration(request);
    }
}
