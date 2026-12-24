package com.yeyamo_mobile.api.user_service.infrastructure.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * H1.1 - Les routes internes de user-service repondaient 401 a tous les clients.
 *
 * <p><strong>La cause racine.</strong> {@code SecurityConfig:26-33} ne declarait
 * AUCUNE regle pour {@code /internal/**} : ces chemins tombaient donc dans
 * {@code .anyRequest().authenticated()}. Les clients internes envoient
 * {@code X-Internal-Token} et PAS de jeton JWT -- Spring Security refusait donc
 * immediatement, avant tout controleur et avant le filtre qui lit le jeton
 * interne. C'est ce qui explique le {@code durationMs} de 1 a 9 ms releve en
 * production : rien n'etait execute.</p>
 *
 * <p><strong>Ce qui prouve que le secret n'etait pas en cause.</strong> Les neuf
 * autres services qui exposent des routes internes declarent tous
 * {@code .requestMatchers("/internal/**").permitAll()} -- par exemple
 * {@code event-service/SecurityConfig:27} -- et laissent le filtre partage
 * {@code InternalServiceTokenFilter} verifier l'en-tete. Seuls user-service et
 * content-service ne le faisaient pas. L'empreinte identique du secret dans les
 * deux conteneurs confirme le diagnostic : le secret n'etait jamais lu.</p>
 *
 * <p>Ce test rejoue l'appel EXACT du client -- meme chemin, meme en-tete -- a
 * travers la vraie chaine de securite, filtres compris.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "yeyamo.security.internal-token=test-internal-token")
class InternalRoutesAreReachableTest {

    /**
     * {@code @AutoConfigureMockMvc} monte la chaine COMPLETE : la chaine de
     * filtres de Spring Security ET les filtres enregistres par
     * {@code FilterRegistrationBean}, donc le vrai
     * {@code InternalServiceTokenFilter} du starter partage
     * ({@code HardeningAutoConfiguration:66}). C'est ce qui rend ce test
     * concluant dans les deux sens : il voit le refus de Spring Security comme
     * il verra le refus du filtre interne.
     */
    @Autowired private MockMvc mockMvc;

    private MockMvc mvc() {
        return mockMvc;
    }

    /**
     * L'appel de feed-service, tel quel : il ne doit PLUS rendre 401.
     *
     * <p>C'est l'assertion qui etait rouge : la chaine rendait 401 sans jamais
     * atteindre le filtre interne. Le code attendu n'est pas forcement 200 -- le
     * compte demande n'existe pas dans la base de test -- mais il ne doit jamais
     * etre 401 : un refus d'authentification signifie que la regle de securite a
     * refuse, et c'est exactement le defaut.</p>
     */
    @Test
    void theHiddenRouteNoLongerRefusesAValidInternalToken() throws Exception {
        mvc().perform(get("/internal/users/social/hidden")
                        .param("authUserId", "00000000-0000-0000-0000-000000000001")
                        .header("X-Internal-Token", "test-internal-token"))
                .andExpect(result -> {
                    int code = result.getResponse().getStatus();
                    if (code == 401) {
                        throw new AssertionError("la chaine de securite refuse encore le jeton interne (401)");
                    }
                });
    }

    /** Le meme appel pour content-access, celui de content-service. */
    @Test
    void theContentAccessRouteNoLongerRefusesAValidInternalToken() throws Exception {
        mvc().perform(get("/internal/users/social/content-access")
                        .param("viewerAuthUserId", "00000000-0000-0000-0000-000000000001")
                        .param("authorAuthUserId", "00000000-0000-0000-0000-000000000002")
                        .header("X-Internal-Token", "test-internal-token"))
                .andExpect(result -> {
                    if (result.getResponse().getStatus() == 401) {
                        throw new AssertionError("content-access refuse encore le jeton interne (401)");
                    }
                });
    }

    /** Et pour display-names, celui de notification-service. */
    @Test
    void theDisplayNamesRouteNoLongerRefusesAValidInternalToken() throws Exception {
        mvc().perform(get("/internal/users/display-names")
                        .param("authUserIds", "00000000-0000-0000-0000-000000000001")
                        .header("X-Internal-Token", "test-internal-token"))
                .andExpect(result -> {
                    if (result.getResponse().getStatus() == 401) {
                        throw new AssertionError("display-names refuse encore le jeton interne (401)");
                    }
                });
    }

    /**
     * SANS jeton, la route reste fermee.
     *
     * <p>C'est l'autre moitie du contrat, et elle compte autant : ouvrir la
     * chaine de securite a {@code /internal/**} ne doit pas ouvrir la route. Le
     * filtre partage prend le relais et refuse.</p>
     */
    @Test
    void withoutATokenTheRouteStaysClosed() throws Exception {
        mvc().perform(get("/internal/users/social/hidden")
                        .param("authUserId", "00000000-0000-0000-0000-000000000001"))
                .andExpect(status().isUnauthorized());
    }

    /** Avec un MAUVAIS jeton, egalement refusee. */
    @Test
    void withAWrongTokenTheRouteStaysClosed() throws Exception {
        mvc().perform(get("/internal/users/social/hidden")
                        .param("authUserId", "00000000-0000-0000-0000-000000000001")
                        .header("X-Internal-Token", "mauvais-jeton"))
                .andExpect(status().isUnauthorized());
    }
}
