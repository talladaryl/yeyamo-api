package com.yeyamo.security.hardening;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * T2-A 8. La connexion temps reel du mobile, refusee en continu.
 *
 * <p><strong>Le defaut mesure.</strong> {@code GET /ws/messaging} repondait 403
 * sans discontinuer : {@code security_request_rejected code=ORIGIN_NOT_ALLOWED
 * method=GET path=/ws/messaging}. React Native ne permet pas d'omettre
 * {@code Origin} sur une WebSocket : son module le CALCULE depuis l'URL --
 * {@code wss://api.exemple} devient {@code https://api.exemple} -- et l'envoie
 * toujours, Android comme iOS, Expo Go comme build natif. Le telephone
 * annoncait donc l'origine de l'API elle-meme, absente de
 * {@code yeyamo.security.allowed-origins}, qui ne liste que des origines de
 * NAVIGATEUR.</p>
 *
 * <p><strong>Ce que ces tests protegent.</strong> La regle ne doit rien ouvrir
 * d'autre : un site tiers reste refuse, un autre chemin reste refuse, une
 * requete ordinaire depuis notre propre origine reste soumise a la liste. Ils
 * echouaient avant la correction : le premier seul passait... a l'envers.</p>
 */
class WebSocketHandshakeOriginTests {

    private static final String API = "https://api.yeyamo.example";

    private HardeningProperties properties() {
        HardeningProperties properties = new HardeningProperties();
        // La console d'administration, et elle seule : exactement la production.
        properties.setAllowedOrigins(List.of("https://admin.yeyamo.example"));
        properties.setTrustForwardedProto(true);
        return properties;
    }

    private MockHttpServletRequest handshake(String path, String origin) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRequestURI(path);
        request.addHeader("Upgrade", "websocket");
        request.addHeader("Connection", "Upgrade");
        request.addHeader("Host", "api.yeyamo.example");
        request.addHeader("X-Forwarded-Proto", "https");
        request.addHeader("X-Forwarded-Host", "api.yeyamo.example");
        if (origin != null) request.addHeader("Origin", origin);
        return request;
    }

    private int statusOf(HardeningProperties properties, MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        new SecurityHardeningFilter(properties).doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    @DisplayName("le client mobile est accepté : son origine est celle de l'API elle-même")
    void theMobileClientIsAccepted() throws Exception {
        assertEquals(200, statusOf(properties(), handshake("/ws/messaging", API)));
    }

    @Test
    @DisplayName("un site tiers reste refusé, même sur le chemin de la messagerie")
    void aThirdPartySiteIsStillRefused() throws Exception {
        assertEquals(403, statusOf(properties(), handshake("/ws/messaging", "https://evil.example")));
    }

    @Test
    @DisplayName("une origine qui ressemble à la nôtre reste refusée")
    void aLookalikeOriginIsStillRefused() throws Exception {
        assertEquals(403, statusOf(properties(), handshake("/ws/messaging", "https://api.yeyamo.example.evil.com")));
        assertEquals(403, statusOf(properties(), handshake("/ws/messaging", "http://api.yeyamo.example")));
    }

    @Test
    @DisplayName("la règle ne vaut que pour les chemins déclarés")
    void theRuleOnlyAppliesToDeclaredPaths() throws Exception {
        assertEquals(403, statusOf(properties(), handshake("/api/v1/users/me", API)));
        assertEquals(403, statusOf(properties(), handshake("/ws/autre-chose", API)));
    }

    @Test
    @DisplayName("la règle ne vaut que pour une poignée de main WebSocket")
    void theRuleOnlyAppliesToAHandshake() throws Exception {
        MockHttpServletRequest ordinary = new MockHttpServletRequest("GET", "/ws/messaging");
        ordinary.setRequestURI("/ws/messaging");
        ordinary.addHeader("Host", "api.yeyamo.example");
        ordinary.addHeader("X-Forwarded-Proto", "https");
        ordinary.addHeader("Origin", API);

        assertEquals(403, statusOf(properties(), ordinary), "sans en-tête Upgrade, rien n'est accordé");
    }

    @Test
    @DisplayName("la console d'administration continue de passer, partout")
    void theAdministrationConsoleStillPasses() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/admin/users");
        request.setRequestURI("/api/v1/admin/users");
        request.addHeader("Origin", "https://admin.yeyamo.example");

        assertEquals(200, statusOf(properties(), request));
    }

    @Test
    @DisplayName("une requête sans origine reste acceptée, comme avant")
    void aRequestWithoutAnOriginIsStillAccepted() throws Exception {
        assertEquals(200, statusOf(properties(), handshake("/ws/messaging", null)));
    }

    @Test
    @DisplayName("sans confiance dans les en-têtes du proxy, l'hôte réel fait foi")
    void withoutProxyTrustTheRealHostDecides() throws Exception {
        HardeningProperties properties = properties();
        properties.setTrustForwardedProto(false);

        MockHttpServletRequest request = handshake("/ws/messaging", "http://api.yeyamo.example");
        // `X-Forwarded-Proto` n'est plus cru : le schéma retombe sur http, donc
        // c'est l'origine en http qui correspond, et celle en https est refusée.
        assertEquals(200, statusOf(properties, request));
        assertEquals(403, statusOf(properties, handshake("/ws/messaging", API)));
    }

    @Test
    @DisplayName("la liste des chemins est configurable, et fermée par défaut")
    void thePathListIsConfigurableAndClosedByDefault() throws Exception {
        assertEquals(List.of("/ws/messaging"), new HardeningProperties().getWebsocketPaths());

        HardeningProperties properties = properties();
        properties.setWebsocketPaths(List.of());
        assertEquals(403, statusOf(properties, handshake("/ws/messaging", API)),
            "une liste vide ferme la règle");
    }
}
