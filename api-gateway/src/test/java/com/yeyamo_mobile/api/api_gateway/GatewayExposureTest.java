package com.yeyamo_mobile.api.api_gateway;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Ce que la Gateway laisse joignable depuis l'exterieur, et ce qu'elle ferme (R2 lot A).
 *
 * <p>Quatre familles de chemins ne doivent jamais etre publiques en production :
 * {@code /actuator/**} au-dela de {@code health} et {@code info}, la documentation OpenAPI,
 * Swagger, et {@code /internal/**}. Ce test l'affirme chemin par chemin, parce qu'une
 * configuration de securite se relit mal : un {@code anyRequest().authenticated()} en fin
 * de chaine donne l'impression que tout est couvert, alors qu'il <strong>ouvre</strong> a
 * tout compte connecte ce qui n'a pas ete restreint avant lui.</p>
 *
 * <p>C'est exactement le defaut que ce test a servi a fermer : {@code /actuator/metrics} et
 * {@code /actuator/prometheus} tombaient dans ce {@code anyRequest()}, donc un explorateur
 * ordinaire pouvait lire le nom de chaque service en aval et le detail de chaque route.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class GatewayExposureTest {

    @Autowired
    private MockMvc mvc;

    // ---- 1. Ce qui doit rester ouvert -----------------------------------

    @Test
    @DisplayName("La sonde de vivacite reste publique : le proxy de Dokploy s'en sert")
    void healthStaysPublic() throws Exception {
        mvc.perform(get("/actuator/health"))
            .andExpect(result -> {
                int code = result.getResponse().getStatus();
                if (code == 401 || code == 403) {
                    throw new AssertionError("/actuator/health doit rester public, recu " + code);
                }
            });
    }

    // ---- 2. Actuator, au-dela de health et info -------------------------

    @Test
    @DisplayName("Un anonyme n'atteint pas /actuator/metrics")
    void anonymousCannotReadMetrics() throws Exception {
        mvc.perform(get("/actuator/metrics"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Un compte connecte ordinaire n'atteint pas /actuator/metrics")
    void plainUserCannotReadMetrics() throws Exception {
        // Le cas que `anyRequest().authenticated()` laissait passer.
        mvc.perform(get("/actuator/metrics").with(jwt().authorities(() -> "ROLE_USER")))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Un compte connecte ordinaire n'atteint pas /actuator/prometheus")
    void plainUserCannotReadPrometheus() throws Exception {
        mvc.perform(get("/actuator/prometheus").with(jwt().authorities(() -> "ROLE_USER")))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Un partenaire n'atteint pas Actuator non plus")
    void partnerCannotReadActuator() throws Exception {
        mvc.perform(get("/actuator/prometheus").with(jwt().authorities(() -> "ROLE_PARTNER")))
            .andExpect(status().isForbidden());
    }

    // ---- 3. OpenAPI et Swagger ------------------------------------------

    @Test
    @DisplayName("La documentation OpenAPI d'un service n'est pas publique")
    void serviceApiDocsAreNotPublic() throws Exception {
        // 31 routes /docs/<service>/v3/api-docs existent sur la Gateway : elles
        // exposeraient toute la surface de l'API si elles etaient ouvertes.
        mvc.perform(get("/docs/auth/v3/api-docs"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Un compte ordinaire ne lit pas la documentation OpenAPI")
    void plainUserCannotReadApiDocs() throws Exception {
        mvc.perform(get("/docs/auth/v3/api-docs").with(jwt().authorities(() -> "ROLE_USER")))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Swagger n'est pas public")
    void swaggerIsNotPublic() throws Exception {
        mvc.perform(get("/swagger-ui.html"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("/v3/api-docs n'est pas public")
    void apiDocsRootIsNotPublic() throws Exception {
        mvc.perform(get("/v3/api-docs"))
            .andExpect(status().isUnauthorized());
    }

    // ---- 4. Les routes internes -----------------------------------------

    @Test
    @DisplayName("Aucune route de la Gateway ne mene a /internal/**")
    void internalRoutesAreNotProxied() throws Exception {
        // Double barriere : aucune route n'est declaree vers /internal/**, et chaque
        // service exige en plus X-Internal-Token (InternalServiceTokenFilter). Le
        // statut attendu est donc un refus, jamais un 200.
        mvc.perform(get("/internal/partners/by-owner/owner-1"))
            .andExpect(result -> {
                int code = result.getResponse().getStatus();
                if (code == 200) {
                    throw new AssertionError("/internal/** ne doit jamais repondre 200 par la Gateway");
                }
            });
    }

    @Test
    @DisplayName("Un compte ordinaire n'atteint pas /internal/** non plus")
    void plainUserCannotReachInternal() throws Exception {
        mvc.perform(get("/internal/partners/by-owner/owner-1").with(jwt().authorities(() -> "ROLE_USER")))
            .andExpect(result -> {
                int code = result.getResponse().getStatus();
                if (code == 200) {
                    throw new AssertionError("/internal/** ne doit jamais repondre 200, recu " + code);
                }
            });
    }
}
