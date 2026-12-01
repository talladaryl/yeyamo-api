package com.yeyamo_mobile.api.partner_service.interfaces.rest;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Qui peut lire un dossier partenaire, et qui reçoit <strong>403 et non 500</strong>.
 *
 * <p>R2 : ces lectures n'avaient aucun test. Elles portent les pièces d'identité des
 * partenaires — la donnée la plus sensible de la plateforme — et leur cloisonnement
 * repose entièrement sur des `@PreAuthorize` qui n'étaient vérifiés par rien.</p>
 *
 * <p>La distinction testée ici est volontaire et vaut d'être rendue explicite :
 * `SUPPORT` voit la <strong>liste</strong> et le <strong>détail</strong> d'un dossier,
 * mais <strong>pas</strong> le KYC, ni l'historique de validation, ni les documents.
 * Un agent d'assistance peut répondre à une question sans ouvrir une carte
 * d'identité.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AdminPartnerSecurityTest {

    private static final UUID PARTNER = UUID.fromString("11111111-1111-1111-8111-111111111111");
    private static final UUID DOCUMENT = UUID.fromString("22222222-2222-2222-8222-222222222222");

    @Autowired
    private MockMvc mvc;

    // ---- 1. Sans jeton : 401 --------------------------------------------

    @Test
    @DisplayName("Un visiteur anonyme ne voit aucune liste de dossiers")
    void anonymousCannotListPartners() throws Exception {
        mvc.perform(get("/api/v1/admin/partners"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Un visiteur anonyme ne voit aucune pièce d'identité")
    void anonymousCannotReadADocument() throws Exception {
        mvc.perform(get("/api/v1/admin/partners/{p}/kyc/documents/{d}", PARTNER, DOCUMENT))
            .andExpect(status().isUnauthorized());
    }

    // ---- 2. Un compte ordinaire : 403, jamais 500 -----------------------

    @Test
    @DisplayName("Un compte USER reçoit 403 sur la liste, et non 500")
    void plainUserIsForbiddenOnTheList() throws Exception {
        mvc.perform(get("/api/v1/admin/partners").with(jwt().authorities(() -> "ROLE_USER")))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Un compte PARTNER ne lit pas les dossiers des autres")
    void partnerIsForbiddenOnTheList() throws Exception {
        // Un partenaire approuve reste un compte ordinaire vis-a-vis de
        // l'administration : le role PARTNER n'ouvre aucune route /admin/**.
        mvc.perform(get("/api/v1/admin/partners").with(jwt().authorities(() -> "ROLE_PARTNER")))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Un compte USER reçoit 403 sur une pièce d'identité")
    void plainUserIsForbiddenOnADocument() throws Exception {
        mvc.perform(get("/api/v1/admin/partners/{p}/kyc/documents/{d}", PARTNER, DOCUMENT)
                .with(jwt().authorities(() -> "ROLE_USER")))
            .andExpect(status().isForbidden());
    }

    // ---- 3. La cloison SUPPORT : il lit, mais ne voit pas le KYC --------

    @Test
    @DisplayName("SUPPORT peut lister les dossiers")
    void supportCanListPartners() throws Exception {
        mvc.perform(get("/api/v1/admin/partners").with(jwt().authorities(() -> "ROLE_SUPPORT")))
            .andExpect(status().isOk());
    }

    @Test
    @DisplayName("SUPPORT ne voit pas le KYC d'un dossier")
    void supportIsForbiddenOnKyc() throws Exception {
        mvc.perform(get("/api/v1/admin/partners/{p}/kyc", PARTNER)
                .with(jwt().authorities(() -> "ROLE_SUPPORT")))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("SUPPORT ne voit pas l'historique de validation")
    void supportIsForbiddenOnValidationHistory() throws Exception {
        mvc.perform(get("/api/v1/admin/partners/{p}/validation-history", PARTNER)
                .with(jwt().authorities(() -> "ROLE_SUPPORT")))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("SUPPORT ne voit aucune pièce d'identité")
    void supportIsForbiddenOnADocument() throws Exception {
        mvc.perform(get("/api/v1/admin/partners/{p}/kyc/documents/{d}", PARTNER, DOCUMENT)
                .with(jwt().authorities(() -> "ROLE_SUPPORT")))
            .andExpect(status().isForbidden());
    }

    // ---- 4. ADMIN passe la cloison --------------------------------------

    @Test
    @DisplayName("ADMIN atteint le KYC : 404 sur un dossier inconnu, pas 403")
    void adminReachesKyc() throws Exception {
        // Le statut attendu n'est pas 200 : le dossier n'existe pas dans cette base
        // de test. Ce qui compte est que l'autorisation soit franchie — donc tout
        // sauf 401 et 403.
        mvc.perform(get("/api/v1/admin/partners/{p}/kyc", PARTNER)
                .with(jwt().authorities(() -> "ROLE_ADMIN")))
            .andExpect(result -> {
                int code = result.getResponse().getStatus();
                if (code == 401 || code == 403) {
                    throw new AssertionError("ADMIN doit franchir l'autorisation, reçu " + code);
                }
            });
    }
}
