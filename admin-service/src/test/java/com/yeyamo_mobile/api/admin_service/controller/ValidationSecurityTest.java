package com.yeyamo_mobile.api.admin_service.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Qui peut <strong>décider</strong> du sort d'un dossier partenaire.
 *
 * <p>C'est la route la plus lourde de conséquences de toute la plateforme : elle émet
 * `partner.approved`, qui accorde le rôle `PARTNER` dans auth-service et ouvre la
 * publication dans cinq services. Elle n'avait aucun test d'autorisation.</p>
 *
 * <p>Un compte sans rôle d'administration doit recevoir <strong>403, et non 500</strong>.
 * La distinction compte : un 500 serait lu comme une panne, journalisé comme telle, et
 * masquerait une tentative d'accès.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class ValidationSecurityTest {

    private static final UUID VALIDATION = UUID.fromString("33333333-3333-3333-8333-333333333333");
    private static final String REVIEW_BODY = "{\"status\":\"APPROVED\",\"reviewComment\":\"dossier complet\"}";

    @Autowired
    private MockMvc mvc;

    // ---- 1. Sans jeton ---------------------------------------------------

    @Test
    @DisplayName("Un visiteur anonyme ne décide de rien")
    void anonymousCannotReview() throws Exception {
        mvc.perform(patch("/api/v1/admin/validations/partners/{id}/review", VALIDATION)
                .contentType("application/json").content(REVIEW_BODY))
            .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Un visiteur anonyme ne voit pas les dossiers à valider")
    void anonymousCannotList() throws Exception {
        mvc.perform(get("/api/v1/admin/validations/partners"))
            .andExpect(status().isUnauthorized());
    }

    // ---- 2. Un compte ordinaire : 403, jamais 500 ------------------------

    @Test
    @DisplayName("Un compte USER reçoit 403 sur la décision, et non 500")
    void plainUserIsForbiddenOnReview() throws Exception {
        mvc.perform(patch("/api/v1/admin/validations/partners/{id}/review", VALIDATION)
                .with(jwt().authorities(() -> "ROLE_USER"))
                .contentType("application/json").content(REVIEW_BODY))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Un compte PARTNER ne peut pas s'approuver lui-même")
    void partnerCannotApproveItself() throws Exception {
        // Le cas le plus important de ce fichier : sans cette barriere, un
        // partenaire en attente pourrait se valider seul et publier aussitot.
        mvc.perform(patch("/api/v1/admin/validations/partners/{id}/review", VALIDATION)
                .with(jwt().authorities(() -> "ROLE_PARTNER"))
                .contentType("application/json").content(REVIEW_BODY))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("SUPPORT ne décide pas : il n'est pas dans la liste des rôles")
    void supportIsForbiddenOnReview() throws Exception {
        // `@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")` : SUPPORT lit les
        // dossiers chez partner-service mais ne tranche pas.
        mvc.perform(patch("/api/v1/admin/validations/partners/{id}/review", VALIDATION)
                .with(jwt().authorities(() -> "ROLE_SUPPORT"))
                .contentType("application/json").content(REVIEW_BODY))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("MODERATOR décide des lieux, pas des partenaires")
    void moderatorIsForbiddenOnPartnerReview() throws Exception {
        mvc.perform(patch("/api/v1/admin/validations/partners/{id}/review", VALIDATION)
                .with(jwt().authorities(() -> "ROLE_MODERATOR"))
                .contentType("application/json").content(REVIEW_BODY))
            .andExpect(status().isForbidden());
    }

    // ---- 3. ADMIN franchit l'autorisation -------------------------------

    @Test
    @DisplayName("ADMIN franchit l'autorisation sur la décision")
    void adminReachesReview() throws Exception {
        // Le dossier n'existe pas dans cette base de test : le statut final
        // importe peu, seul compte le franchissement de l'autorisation.
        mvc.perform(patch("/api/v1/admin/validations/partners/{id}/review", VALIDATION)
                .with(jwt().authorities(() -> "ROLE_ADMIN"))
                .contentType("application/json").content(REVIEW_BODY))
            .andExpect(result -> {
                int code = result.getResponse().getStatus();
                if (code == 401 || code == 403) {
                    throw new AssertionError("ADMIN doit franchir l'autorisation, reçu " + code);
                }
            });
    }

    @Test
    @DisplayName("ADMIN peut lister les dossiers à valider")
    void adminCanList() throws Exception {
        mvc.perform(get("/api/v1/admin/validations/partners").with(jwt().authorities(() -> "ROLE_ADMIN")))
            .andExpect(status().isOk());
    }
}
