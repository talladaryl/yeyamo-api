package com.yeyamo_mobile.api.place_service;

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
 * <p>La route choisie est {@code GET /api/v1/admin/places}, reservee a {@code MODERATOR}, {@code ADMIN} et {@code SUPER_ADMIN}.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AccessDeniedContractTest {

    @Autowired
    private MockMvc mvc;

    @Test
    @DisplayName("Un compte sans le role requis recoit 403 et le code ACCESS_DENIED")
    void deniedRoleGetsForbidden() throws Exception {
        mvc.perform(get("/api/v1/admin/places").with(jwt().authorities(() -> "ROLE_USER")))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    @DisplayName("Sans jeton, la reponse est 401 : l'authentification passe avant l'autorisation")
    void anonymousGetsUnauthorized() throws Exception {
        mvc.perform(get("/api/v1/admin/places"))
            .andExpect(status().isUnauthorized());
    }
}
