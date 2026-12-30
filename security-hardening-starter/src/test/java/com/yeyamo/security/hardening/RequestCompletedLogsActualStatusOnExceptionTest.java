package com.yeyamo.security.hardening;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * G0.6 c — le journal dit le statut REELLEMENT envoye, meme quand l'exception
 * remonte jusqu'a la servlet.
 *
 * <p><strong>Le defaut, et pourquoi il a coute cher.</strong> Le bloc
 * {@code finally} de {@code SecurityHardeningFilter} lisait
 * {@code response.getStatus()}. Or quand {@code chain.doFilter} leve, le
 * {@code finally} s'execute AVANT que le conteneur ait pose le 500 : le statut
 * vaut encore 200, sa valeur par defaut. Le journal ecrivait donc
 * {@code http_request_completed ... status=200} alors que le client recevait
 * 500. La recette du 30/12 montre exactement cela sur ticket-service, douze
 * fois : le journal affirmait que {@code POST /tickets/orders} avait abouti,
 * tandis que l'application recevait une erreur. On a cherche le defaut du mauvais
 * cote pendant tout ce temps.</p>
 *
 * <p><strong>Ce que ce test conduit.</strong> Le vrai filtre, avec une chaine qui
 * leve, et le vrai journal capture par un appendeur. Aucune simulation du
 * journal : c'est la ligne reellement ecrite qui est lue.</p>
 */
class RequestCompletedLogsActualStatusOnExceptionTest {

    private ListAppender<ILoggingEvent> appender;
    private Logger filterLogger;

    @BeforeEach
    void captureTheLog() {
        filterLogger = (Logger) LoggerFactory.getLogger(SecurityHardeningFilter.class);
        appender = new ListAppender<>();
        appender.start();
        filterLogger.addAppender(appender);
        filterLogger.setLevel(Level.DEBUG);
    }

    @AfterEach
    void releaseTheLog() {
        filterLogger.detachAppender(appender);
        appender.stop();
    }

    private static HardeningProperties properties() {
        HardeningProperties properties = new HardeningProperties();
        properties.setAllowedOrigins(List.of("https://app.yeyamo.example"));
        return properties;
    }

    private List<String> linesContaining(String needle) {
        return appender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .filter(message -> message.contains(needle))
                .toList();
    }

    @Test
    @DisplayName("Une exception qui remonte fait ecrire status=500, pas status=200")
    void anEscapingExceptionIsLoggedAsFiveHundred() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/tickets/orders");
        request.setRequestURI("/api/v1/tickets/orders");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThrows(IllegalStateException.class, () -> new SecurityHardeningFilter(properties())
                .doFilter(request, response, (servletRequest, servletResponse) -> {
                    throw new IllegalStateException("la servlet n'a pas fini");
                }));

        List<String> completed = linesContaining("http_request_completed");
        assertEquals(1, completed.size(), String.join(" | ", completed));
        assertAll(
                () -> assertTrue(completed.get(0).contains("status=500"), completed.get(0)),
                () -> assertTrue(!completed.get(0).contains("status=200"), completed.get(0)),
                () -> assertTrue(completed.get(0).contains("/api/v1/tickets/orders"), completed.get(0)));
    }

    @Test
    @DisplayName("Et la panne elle-meme est ecrite en ERREUR, avec son type et sa pile")
    void theFailureItselfIsLoggedAtErrorLevel() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/places");
        request.setRequestURI("/api/v1/places");

        assertThrows(IllegalStateException.class, () -> new SecurityHardeningFilter(properties())
                .doFilter(request, new MockHttpServletResponse(), (servletRequest, servletResponse) -> {
                    throw new IllegalStateException("rien");
                }));

        List<ILoggingEvent> errors = appender.list.stream()
                .filter(event -> event.getLevel() == Level.ERROR)
                .toList();
        assertEquals(1, errors.size(), String.valueOf(errors.size()));
        ILoggingEvent failure = errors.get(0);
        assertAll(
                () -> assertTrue(failure.getFormattedMessage().contains("http_request_failed"),
                        failure.getFormattedMessage()),
                () -> assertTrue(failure.getFormattedMessage()
                        .contains("java.lang.IllegalStateException"), failure.getFormattedMessage()),
                () -> assertTrue(failure.getFormattedMessage().contains("correlationId="),
                        failure.getFormattedMessage()),
                // La pile voyage avec l'evenement : c'est elle qui porte le message technique.
                () -> assertTrue(failure.getThrowableProxy() != null, "la pile doit etre jointe"));
    }

    @Test
    @DisplayName("Une reponse normale continue d'etre journalisee avec SON statut")
    void anOrdinaryResponseKeepsItsOwnStatus() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/places/nearby");
        request.setRequestURI("/api/v1/places/nearby");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new SecurityHardeningFilter(properties()).doFilter(request, response, new MockFilterChain());

        List<String> completed = linesContaining("http_request_completed");
        assertEquals(1, completed.size());
        assertTrue(completed.get(0).contains("status=200"), completed.get(0));
        assertTrue(appender.list.stream().noneMatch(event -> event.getLevel() == Level.ERROR),
                "une requete qui aboutit n'ecrit aucune erreur");
    }

    @Test
    @DisplayName("Un refus du filtre lui-meme garde son propre statut, il n'est pas transforme en 500")
    void aRefusalFromTheFilterKeepsItsStatus() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/media/%2e%2e/secrets");
        request.setRequestURI("/api/v1/media/%2e%2e/secrets");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new SecurityHardeningFilter(properties()).doFilter(request, response, new MockFilterChain());

        assertEquals(400, response.getStatus());
        List<String> completed = linesContaining("http_request_completed");
        assertEquals(1, completed.size());
        assertTrue(completed.get(0).contains("status=400"), completed.get(0));
    }

    @Test
    @DisplayName("Aucune donnee personnelle dans la ligne de panne : ni corps, ni en-tete, ni parametre")
    void theFailureLineCarriesNoPersonalData() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/register");
        request.setRequestURI("/api/v1/auth/register");
        request.setQueryString("email=personne@example.com");
        request.addHeader("Authorization", "Bearer un-jeton-qui-ne-doit-pas-sortir");
        request.setContent("{\"email\":\"personne@example.com\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertThrows(IllegalStateException.class, () -> new SecurityHardeningFilter(properties())
                .doFilter(request, new MockHttpServletResponse(), (servletRequest, servletResponse) -> {
                    throw new IllegalStateException("rien");
                }));

        for (ILoggingEvent event : appender.list) {
            String message = event.getFormattedMessage();
            assertAll(
                    () -> assertTrue(!message.contains("personne@example.com"), message),
                    () -> assertTrue(!message.contains("un-jeton-qui-ne-doit-pas-sortir"), message),
                    () -> assertTrue(!message.contains("Bearer"), message));
        }
    }
}
