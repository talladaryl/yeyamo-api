package com.yeyamo_mobile.api.content_service.infrastructure.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * H1.1 - Le contrat des routes internes de content-service.
 *
 * <p>content-service portait le MEME defaut que user-service :
 * {@code SecurityConfig} ne declarait aucune regle pour {@code /internal/**},
 * donc {@code /internal/posts/{id}/owner} ({@code InternalPostController:11})
 * tombait dans {@code .anyRequest().authenticated()} et refusait les appels de
 * service a service, qui portent {@code X-Internal-Token} et pas de JWT. La
 * route n'etait pas encore appelee en production au moment de l'incident, mais
 * le defaut etait identique et aurait casse interaction-service des son premier
 * appel.</p>
 *
 * <p>Les deux moities du contrat sont verifiees ici : avec un jeton interne
 * valide la chaine ne refuse plus, sans jeton (ou avec un mauvais) elle refuse
 * toujours. {@code @AutoConfigureMockMvc} charge la chaine de Spring Security
 * ET les filtres enregistres par {@code FilterRegistrationBean}, donc le vrai
 * {@code InternalServiceTokenFilter}.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "yeyamo.security.internal-token=test-internal-token")
class InternalRoutesAreReachableTest {

    @Autowired private MockMvc mockMvc;

    private String route() {
        return "/internal/posts/" + UUID.randomUUID() + "/owner";
    }

    /**
     * L'appel d'interaction-service, tel quel.
     *
     * <p>La publication demandee n'existe pas dans la base de test, donc le code
     * attendu n'est pas 200 ; ce qui compte est qu'il ne soit plus 401, parce
     * qu'un 401 signifie que la regle de securite a refuse avant d'atteindre le
     * controleur -- exactement le defaut corrige.</p>
     */
    @Test
    void theOwnerRouteNoLongerRefusesAValidInternalToken() throws Exception {
        mockMvc.perform(get(route()).header("X-Internal-Token", "test-internal-token"))
                .andExpect(result -> {
                    if (result.getResponse().getStatus() == 401) {
                        throw new AssertionError("la chaine de securite refuse encore le jeton interne (401)");
                    }
                });
    }

    /** Sans jeton, la route reste fermee : le filtre partage prend le relais. */
    @Test
    void withoutATokenTheRouteStaysClosed() throws Exception {
        mockMvc.perform(get(route())).andExpect(status().isUnauthorized());
    }

    /** Avec un mauvais jeton, egalement refusee. */
    @Test
    void withAWrongTokenTheRouteStaysClosed() throws Exception {
        mockMvc.perform(get(route()).header("X-Internal-Token", "mauvais-jeton"))
                .andExpect(status().isUnauthorized());
    }
}
