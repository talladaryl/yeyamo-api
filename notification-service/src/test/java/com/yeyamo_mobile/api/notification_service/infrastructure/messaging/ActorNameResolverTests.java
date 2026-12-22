package com.yeyamo_mobile.api.notification_service.infrastructure.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;

/**
 * CP 8.2 — le nom de l'auteur, resolu sans jamais retenir la notification.
 *
 * <p>Constat de Daryl : « 52 vous avez recu un message ». Les modeles
 * substituaient {@code senderId} parce qu'aucun evenement ne porte de nom et
 * qu'aucune route ne permettait d'en resoudre un sans jeton de visiteur.</p>
 *
 * <p>Ces tests tournent contre de VRAIES sockets : un service qui accepte puis
 * se tait, un 500, un succes. Le delai est mesure, pas suppose.</p>
 */
class ActorNameResolverTests {

    private static final String TOKEN = "jeton-interne-de-test";

    private ActorNameResolver resolverFor(String baseUrl) {
        return new ActorNameResolver(RestClient.builder(), baseUrl, TOKEN, 1000, 2000, 10);
    }

    @Test
    @DisplayName("Un service d'identites muet rend le repli, en moins de 3 secondes")
    void aSilentNeighbourFallsBackQuickly() throws Exception {
        try (ServerSocket silent = new ServerSocket(0, 1, InetSocketAddress.createUnresolved("localhost", 0).getAddress())) {
            ActorNameResolver resolver = resolverFor("http://localhost:" + silent.getLocalPort());

            Instant started = Instant.now();
            String name = resolver.nameOf("42");
            Duration elapsed = Duration.between(started, Instant.now());

            assertEquals(ActorNameResolver.UNKNOWN_ACTOR, name);
            assertTrue(elapsed.toMillis() < 3_000,
                    "le repli doit arriver vite, pris " + elapsed.toMillis() + " ms");
            // Et surtout : jamais l'identifiant.
            assertFalse(name.contains("42"), name);
        }
    }

    @Test
    @DisplayName("Un 500 ne fait pas tomber la notification, et n'est pas rejoue")
    void anErrorIsNotRetried() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/internal/users/display-names", exchange -> {
            calls.incrementAndGet();
            exchange.sendResponseHeaders(500, 0);
            exchange.close();
        });
        server.start();
        try {
            ActorNameResolver resolver = resolverFor("http://localhost:" + server.getAddress().getPort());

            assertEquals(ActorNameResolver.UNKNOWN_ACTOR, resolver.nameOf("42"));
            assertEquals(1, calls.get(), "aucune nouvelle tentative");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Le chemin normal rend le nom, et le cache evite la requete suivante")
    void theHappyPathResolvesAndCaches() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/internal/users/display-names", exchange -> {
            calls.incrementAndGet();
            byte[] body = "[{\"authUserId\":\"42\",\"displayName\":\"Daryl\"}]".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            ActorNameResolver resolver = resolverFor("http://localhost:" + server.getAddress().getPort());

            assertEquals("Daryl", resolver.nameOf("42"));
            assertEquals(1, calls.get());

            // Deuxieme lecture : servie par le cache, aucune requete de plus.
            assertEquals("Daryl", resolver.nameOf("42"));
            assertEquals(1, calls.get(), "une rafale de messages ne doit pas rafaler les requetes");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Un lot rend une entree par identifiant, repli compris")
    void aBatchAlwaysAnswersForEveryIdentifier() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/internal/users/display-names", exchange -> {
            byte[] body = "[{\"authUserId\":\"42\",\"displayName\":\"Daryl\"}]".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            ActorNameResolver resolver = resolverFor("http://localhost:" + server.getAddress().getPort());

            Map<String, String> names = resolver.namesOf(List.of("42", "99"));

            assertEquals("Daryl", names.get("42"));
            assertEquals(ActorNameResolver.UNKNOWN_ACTOR, names.get("99"),
                    "un compte introuvable porte le repli, jamais son identifiant");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Sans jeton de service, le repli vaut aussi : la notification part")
    void aMissingTokenStillSendsTheNotification() throws IOException {
        ActorNameResolver resolver = new ActorNameResolver(
                RestClient.builder(), "http://localhost:1", "", 1000, 2000, 10);

        assertEquals(ActorNameResolver.UNKNOWN_ACTOR, resolver.nameOf("42"));
    }

    @Test
    @DisplayName("Une entree vide ou absente n'interroge personne")
    void blankIdentifiersNeverCallTheNeighbour() {
        ActorNameResolver resolver = resolverFor("http://localhost:1");

        assertEquals(ActorNameResolver.UNKNOWN_ACTOR, resolver.nameOf(null));
        assertEquals(ActorNameResolver.UNKNOWN_ACTOR, resolver.nameOf("  "));
        assertTrue(resolver.namesOf(List.of()).isEmpty());
    }

    @Test
    @DisplayName("Le repli est un mot, jamais un identifiant")
    void theFallbackIsAWord() {
        assertEquals("Quelqu'un", ActorNameResolver.UNKNOWN_ACTOR);
    }
}
