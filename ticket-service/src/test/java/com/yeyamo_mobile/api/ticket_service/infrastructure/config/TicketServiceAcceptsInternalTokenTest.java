package com.yeyamo_mobile.api.ticket_service.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.yeyamo.security.hardening.InternalServiceTokenFilter;

/**
 * CORRECTION B -- ticket-service accepte le jeton de service d'event-service.
 *
 * <p><strong>La cause racine, la MEME que pour les jetons utilisateurs.</strong>
 * {@code InternalServiceTokenFilter} compare l'en-tete {@code X-Internal-Token} a
 * la propriete {@code yeyamo.security.internal-token}. Cette propriete n'existait
 * QUE dans le document partage du config-server
 * (cloud-conf-yeyamo/application.properties:46). ticket-service important ce
 * document en silence, la propriete restait vide, et le filtre est FERME PAR
 * DEFAUT : chaque appel d'event-service sur
 * {@code /internal/tickets/events/{id}/summary} etait refuse, pour les onze
 * evenements du relevé -- alors que les deux conteneurs portent la meme valeur
 * d'{@code INTERNAL_SERVICE_TOKEN}, empreinte verifiee.</p>
 *
 * <p>La propriete est desormais posee aussi dans le fichier du service, avec un
 * defaut VIDE : aucune valeur de secret n'est ecrite, et l'absence reste
 * fermante.</p>
 */
class TicketServiceAcceptsInternalTokenTest {

    private static final String TOKEN = "jeton-de-service-de-test";
    private static final String SUMMARY = "/internal/tickets/events/11111111-1111-1111-1111-111111111111/summary";

    private static MockHttpServletResponse call(String configuredToken, String sentToken) throws Exception {
        InternalServiceTokenFilter filter = new InternalServiceTokenFilter(configuredToken);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", SUMMARY);
        request.setRequestURI(SUMMARY);
        if (sentToken != null) {
            request.addHeader("X-Internal-Token", sentToken);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    @Test
    @DisplayName("Le jeton d'event-service passe quand la propriété est posée")
    void theInternalTokenIsAccepted() throws Exception {
        assertEquals(200, call(TOKEN, TOKEN).getStatus());
    }

    /** Le défaut, reproduit : propriété absente, tout appel interne refusé. */
    @Test
    @DisplayName("Sans la propriété, le filtre refuse tout — c'était le défaut")
    void anEmptyConfigurationRefusesEverything() throws Exception {
        assertAll(
                () -> assertEquals(401, call("", TOKEN).getStatus()),
                () -> assertEquals(401, call(null, TOKEN).getStatus()));
    }

    @Test
    @DisplayName("Un jeton faux ou absent reste refusé")
    void awrongTokenIsStillRefused() throws Exception {
        assertAll(
                () -> assertEquals(401, call(TOKEN, "pas-le-bon").getStatus()),
                () -> assertEquals(401, call(TOKEN, null).getStatus()),
                () -> assertEquals(401, call(TOKEN, "   ").getStatus()));
    }

    /** Les deux côtés lisent la MÊME propriété, et le service la pose chez lui. */
    @Test
    @DisplayName("Les deux côtés lisent la même propriété, posée dans le service")
    void bothSidesReadTheSameProperty() throws Exception {
        String properties = Files.readString(Path.of("src", "main", "resources", "application.properties"),
                StandardCharsets.UTF_8);
        assertTrue(properties.contains("yeyamo.security.internal-token=${INTERNAL_SERVICE_TOKEN:}"),
                "le jeton de service doit etre pose dans le fichier du service, defaut vide");

        Path caller = Path.of("..", "event-service", "src", "main", "java", "com", "yeyamo_mobile", "api",
                "event_service", "partner", "TicketSummaryClient.java");
        String body = Files.readString(caller, StandardCharsets.UTF_8);
        assertAll(
                () -> assertTrue(body.contains("${yeyamo.security.internal-token:}"),
                        "l'appelant doit lire la meme propriete"),
                () -> assertTrue(body.contains("\"X-Internal-Token\""),
                        "et poser le meme en-tete"));
    }
}
