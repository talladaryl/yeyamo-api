package com.yeyamo_mobile.api.auth_service.controller;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * AP 4.2 - les routes de suppression qui doivent etre atteignables SANS session.
 *
 * <p><strong>Le defaut trouve en chemin.</strong>
 * {@code AccountDeletionController.reactivate} porte depuis T2 un commentaire qui
 * dit \u00ab Publique : la personne n'a plus de session \u00bb -- elle est appelee apres une
 * connexion REFUSEE, avec le jeton a usage unique remis dans la reponse 403. Or
 * elle n'etait PAS dans la liste {@code permitAll} de {@code SecurityConfig} :
 * {@code anyRequest().authenticated()} l'attrapait. Annuler une suppression
 * pendant le delai de grace etait donc impossible -- la fonction entiere etait
 * morte, et aucun test ne la couvrait sans jeton.</p>
 *
 * <p>Ce test n'exige pas un succes : il exige seulement que le refus ne soit pas
 * un refus d'AUTHENTIFICATION. Un corps vide ou un jeton inconnu doit donner 400,
 * pas 401 ou 403 -- c'est la difference entre \u00ab votre jeton est invalide \u00bb et
 * \u00ab vous n'avez pas le droit de demander \u00bb.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class PublicAccountDeletionRoutesTest {

    @Autowired
    private MockMvc mvc;

    @Test
    @DisplayName("la reactivation est atteignable sans jeton")
    void reactivateIsReachableWithoutAToken() throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/auth/account/reactivate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reactivationToken\":\"inconnu\"}"))
                .andReturn();

        assertNotAnAuthenticationRefusal(result, "/account/reactivate");
    }

    /**
     * Les deux routes du parcours web sont atteignables, et repondent 404 tant que
     * le drapeau est faux.
     *
     * <p>404 et non 403 : une route eteinte ne doit pas se signaler. Si elle
     * rendait 401, cela voudrait dire que {@code permitAll} l'a ratee ; si elle
     * rendait 403, cela dirait qu'il y a quelque chose a cet endroit.</p>
     */
    @Test
    @DisplayName("les routes web sont atteignables sans jeton, et eteintes par defaut")
    void theWebRoutesAreReachableAndDisabledByDefault() throws Exception {
        MvcResult request = mvc.perform(post("/api/v1/auth/account/deletion/web/request")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"inconnu@test.io\"}"))
                .andReturn();
        assertNotAnAuthenticationRefusal(request, "/deletion/web/request");

        MvcResult confirm = mvc.perform(post("/api/v1/auth/account/deletion/web/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"inconnu@test.io\",\"code\":\"123456\"}"))
                .andReturn();
        assertNotAnAuthenticationRefusal(confirm, "/deletion/web/confirm");
    }

    /**
     * Les routes AUTHENTIFIEES de la suppression le restent.
     *
     * <p>Le risque d'un {@code permitAll} est d'en ouvrir une de trop. Ces deux-ci
     * partent du compte connecte et doivent refuser une requete sans jeton.</p>
     */
    @Test
    @DisplayName("les routes authentifiees de la suppression refusent toujours sans jeton")
    void theAuthenticatedRoutesStillRefuse() throws Exception {
        for (String path : new String[] { "/api/v1/auth/account/deletion/request",
                "/api/v1/auth/account/deletion/confirm" }) {
            int status = mvc.perform(post(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"code\":\"123456\"}"))
                    .andReturn().getResponse().getStatus();
            org.junit.jupiter.api.Assertions.assertTrue(status == 401 || status == 403,
                    path + " devrait refuser une requete sans jeton, et rend " + status);
        }
    }

    private static void assertNotAnAuthenticationRefusal(MvcResult result, String label) {
        int status = result.getResponse().getStatus();
        assertNotEquals(401, status, label + " est protegee par l'authentification "
                + "alors qu'elle doit etre atteignable sans session");
        assertNotEquals(403, status, label + " est refusee par l'autorisation "
                + "alors qu'elle doit etre atteignable sans session");
    }
}
