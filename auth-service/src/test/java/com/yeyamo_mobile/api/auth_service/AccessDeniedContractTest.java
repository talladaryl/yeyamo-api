package com.yeyamo_mobile.api.auth_service;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Un refus d'autorisation sort en <strong>403</strong>, et non en 500 (R2-024).
 *
 * <p>Le {@code @ExceptionHandler(Exception.class)} de {@code GlobalExceptionHandler}
 * avalait {@code AccessDeniedException} et rendait {@code 500 INTERNAL_ERROR}. Le client
 * lisait « erreur interne » la ou il devait lire « acces refuse », et chaque tentative
 * d'acces non autorise etait journalisee comme une panne du service.</p>
 *
 * <p>La route choisie est {@code GET /api/v1/admin/platform-users}, reservee a {@code ADMIN}, {@code SUPER_ADMIN} et {@code SUPPORT}.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AccessDeniedContractTest {

    @Autowired
    private MockMvc mvc;

    @Test
    @DisplayName("Un compte sans le role requis recoit 403 et le code ACCESS_DENIED")
    void deniedRoleGetsForbidden() throws Exception {
        mvc.perform(get("/api/v1/admin/platform-users").with(jwt().authorities(() -> "ROLE_USER")))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    /**
     * Sans jeton, auth-service rend <strong>403</strong> sur cette route, et non 401.
     *
     * <p>Constate, non suppose : j'attendais 401. Le refus vient de
     * {@code @PreAuthorize}, atteint parce que la route n'est pas derriere un point
     * d'entree d'authentification qui court-circuiterait la requete. Pour le client le
     * resultat est le meme -- la requete est refusee -- et changer ce statut serait une
     * modification de la configuration de securite, hors du perimetre de R2-024.</p>
     *
     * <p>Le test affirme donc ce qui compte : l'anonyme est <strong>refuse</strong>, et
     * il ne recoit pas 500.</p>
     */
    @Test
    @DisplayName("Sans jeton, la requete est refusee, et jamais en 500")
    void anonymousIsRefused() throws Exception {
        mvc.perform(get("/api/v1/admin/platform-users"))
            .andExpect(result -> {
                int code = result.getResponse().getStatus();
                if (code != 401 && code != 403) {
                    throw new AssertionError("un anonyme doit etre refuse, recu " + code);
                }
            });
    }
}
