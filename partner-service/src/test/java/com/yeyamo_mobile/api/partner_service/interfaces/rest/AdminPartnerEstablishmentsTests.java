package com.yeyamo_mobile.api.partner_service.interfaces.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.yeyamo_mobile.api.partner_service.application.AdminPartnerService;

import tools.jackson.databind.json.JsonMapper;

/**
 * L'onglet « Etablissements » d'une fiche partenaire (C6 0.2).
 *
 * <p>Ce que ce test fixe. Le corps de reponse etait un
 * {@code com.fasterxml.jackson.databind.JsonNode} -- Jackson 2 -- que le
 * convertisseur HTTP de Spring Boot 4.1, qui est Jackson 3, ne sait pas
 * serialiser : la requete compilait, passait l'autorisation, puis tombait en
 * {@code InvalidDefinitionException}, donc en 500. C'est exactement la cause de
 * C7 E4.</p>
 *
 * <p>Le service est double : ce qui est verifie ici est la SERIALISATION du
 * document relaye, champ pour champ, et non l'appel a place-service.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AdminPartnerEstablishmentsTests {

    private static final UUID PARTNER = UUID.fromString("33333333-3333-4333-8333-333333333333");

    /**
     * L'en-tete relaye. Il n'est volontairement pas prefixe par {@code Bearer} :
     * le filtre de ressource protegee essaierait alors de decoder ce jeton
     * factice et repondrait 401, ce qui masquerait la seule chose testee ici.
     * Le contexte d'authentification vient de {@code jwt()}, et le service est
     * double : la valeur de l'en-tete n'a aucune portee.
     */
    private static final String RELAYED = "jeton-de-test";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AdminPartnerService service;

    /** La forme reelle d'une page de place-service, reduite a ce qui compte ici. */
    private static final String PLACES = """
            {"content":[{"id":"44444444-4444-4444-8444-444444444444","name":"Chez Nkolo",\
            "city":"Douala","status":"PUBLISHED"}],"totalElements":1,"totalPages":1,"number":0}""";

    @Test
    @DisplayName("200, et le document est rendu champ pour champ")
    void theTabAnswersWithTheRelayedDocument() throws Exception {
        when(service.establishments(any(UUID.class), anyString()))
                .thenReturn(JsonMapper.builder().build().readTree(PLACES));

        mvc.perform(get("/api/v1/admin/partners/{id}/establishments", PARTNER)
                        .header(HttpHeaders.AUTHORIZATION, RELAYED)
                        .with(jwt().authorities(() -> "ROLE_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].name").value("Chez Nkolo"))
                .andExpect(jsonPath("$.content[0].city").value("Douala"))
                .andExpect(jsonPath("$.content[0].status").value("PUBLISHED"));
    }

    @Test
    @DisplayName("Une page vide reste un 200, pas un 500")
    void anEmptyPageIsStillTwoHundred() throws Exception {
        when(service.establishments(any(UUID.class), anyString()))
                .thenReturn(JsonMapper.builder().build().readTree("{\"content\":[],\"totalElements\":0}"));

        mvc.perform(get("/api/v1/admin/partners/{id}/establishments", PARTNER)
                        .header(HttpHeaders.AUTHORIZATION, RELAYED)
                        .with(jwt().authorities(() -> "ROLE_SUPPORT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    @DisplayName("Les droits ne changent pas : un compte ordinaire reste refusé")
    void theAuthorisationIsUnchanged() throws Exception {
        mvc.perform(get("/api/v1/admin/partners/{id}/establishments", PARTNER)
                        .header(HttpHeaders.AUTHORIZATION, RELAYED)
                        .with(jwt().authorities(() -> "ROLE_USER")))
                .andExpect(status().isForbidden());
    }
}
