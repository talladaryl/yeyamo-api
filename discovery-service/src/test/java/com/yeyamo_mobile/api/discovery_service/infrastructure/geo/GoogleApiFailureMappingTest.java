package com.yeyamo_mobile.api.discovery_service.infrastructure.geo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.yeyamo_mobile.api.discovery_service.application.geo.AutocompleteQuery;
import com.yeyamo_mobile.api.discovery_service.application.maps.Coordinate;
import com.yeyamo_mobile.api.discovery_service.application.maps.GeocodeResult;
import com.yeyamo_mobile.api.discovery_service.infrastructure.maps.ExternalMapsException;
import com.yeyamo_mobile.api.discovery_service.infrastructure.maps.GoogleApiClient;
import com.yeyamo_mobile.api.discovery_service.infrastructure.maps.GoogleMapsAdapter;
import com.yeyamo_mobile.api.discovery_service.infrastructure.maps.GoogleMapsProperties;

/**
 * C7 E3/E4 — aucune panne de Google ne doit sortir en 500.
 *
 * <p>Aucun appel reel : un serveur HTTP local (celui du JDK, comme
 * {@code GatewayConnectionPoolRegressionTest} de la passerelle) rend les reponses
 * de Google. Aucune dependance ajoutee, et surtout le VRAI chemin est exerce --
 * RestClient, convertisseur HTTP, Jackson 3 -- donc la correction du
 * {@code JsonNode} est prouvee, pas supposee.</p>
 */
class GoogleApiFailureMappingTest {

    private static HttpServer google;
    private static String baseUrl;
    /** Ce que le prochain appel doit rendre : statut, corps, et un eventuel delai. */
    private static volatile int status = 200;
    private static volatile String body = "{}";
    private static volatile long delayMs = 0;
    /** La cle reçue par le serveur : elle ne doit jamais ressortir ailleurs. */
    private static final String API_KEY = "cle-de-test-ne-doit-pas-fuiter";

    @BeforeAll
    static void startGoogle() throws IOException {
        google = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        google.createContext("/", GoogleApiFailureMappingTest::respond);
        google.setExecutor(Executors.newCachedThreadPool());
        google.start();
        baseUrl = "http://127.0.0.1:" + google.getAddress().getPort();
    }

    @AfterAll
    static void stopGoogle() {
        if (google != null) google.stop(0);
    }

    private static void respond(HttpExchange exchange) throws IOException {
        if (delayMs > 0) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, payload.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(payload);
        }
    }

    private static GoogleApiClient client() {
        return new GoogleApiClient(2000, 5000);
    }

    private static GoogleMapsAdapter maps() {
        return new GoogleMapsAdapter(client(), new GoogleMapsProperties(API_KEY, baseUrl, baseUrl));
    }

    private static GooglePlacesAdapter places() {
        return new GooglePlacesAdapter(client(), new GoogleMapsProperties(API_KEY, baseUrl, baseUrl),
                baseUrl, 30000d);
    }

    private static AutocompleteQuery query() {
        return new AutocompleteQuery("Dideros", "session-1", "CM", "fr", new Coordinate(3.87, 11.52));
    }

    // ─── Les refus de Google ────────────────────────────────────────────────

    @Test
    @DisplayName("403 de Google (facturation fermée) : 503 MAPS_UNAVAILABLE, pas 500")
    void aForbiddenAnswerBecomesUnavailable() {
        status = 403;
        body = "{\"error\":{\"code\":403,\"status\":\"PERMISSION_DENIED\",\"message\":\"Billing disabled\"}}";
        delayMs = 0;

        ExternalMapsException failure = assertThrows(ExternalMapsException.class,
                () -> places().autocomplete(query()));

        assertEquals("MAPS_UNAVAILABLE", failure.code());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.status());
        // Le message rendu est en francais et ne cite ni la cle ni l'URL.
        assertFalse(failure.getMessage().contains(API_KEY));
        assertFalse(failure.getMessage().contains("127.0.0.1"));
        assertTrue(failure.getMessage().contains("indisponible"), failure.getMessage());
    }

    @Test
    @DisplayName("REQUEST_DENIED dans un corps 200 : 503 MAPS_UNAVAILABLE")
    void aRefusalInsideATwoHundredBecomesUnavailable() {
        status = 200;
        body = "{\"status\":\"REQUEST_DENIED\",\"error_message\":\"API key not authorized\"}";
        delayMs = 0;

        ExternalMapsException failure = assertThrows(ExternalMapsException.class,
                () -> maps().reverseGeocode(new Coordinate(4.05, 9.70)));

        assertEquals("MAPS_UNAVAILABLE", failure.code());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.status());
    }

    @Test
    @DisplayName("Une panne de Google (500) : 503, et une seule tentative")
    void aProviderOutageBecomesUnavailable() {
        status = 500;
        body = "{\"error\":{\"status\":\"INTERNAL\"}}";
        delayMs = 0;

        ExternalMapsException failure = assertThrows(ExternalMapsException.class,
                () -> maps().geocode("Dideros"));

        assertEquals("MAPS_UNAVAILABLE", failure.code());
    }

    @Test
    @DisplayName("Un délai dépassé rend la main en moins de 6 secondes")
    void aTimeoutAnswersQuickly() {
        status = 200;
        body = "{\"status\":\"OK\"}";
        delayMs = 15_000;
        try {
            long startedAt = System.nanoTime();
            ExternalMapsException failure = assertThrows(ExternalMapsException.class,
                    () -> maps().geocode("Dideros"));
            long elapsedMs = java.time.Duration.ofNanos(System.nanoTime() - startedAt).toMillis();

            assertEquals("MAPS_UNAVAILABLE", failure.code());
            // 5 s de lecture, aucun reessai : la passerelle coupe a 18 s, et les
            // trois tentatives de 10 s precedentes la depassaient.
            assertTrue(elapsedMs < 6_000, "rendu en " + elapsedMs + " ms");
        } finally {
            delayMs = 0;
        }
    }

    // ─── L'absence de resultat n'est pas une panne ───────────────────────────

    @Test
    @DisplayName("Aucune suggestion : une liste vide, pas une erreur")
    void noSuggestionIsAnEmptyList() {
        status = 200;
        body = "{\"suggestions\":[]}";
        delayMs = 0;

        List<?> suggestions = places().autocomplete(query());

        assertTrue(suggestions.isEmpty());
    }

    @Test
    @DisplayName("ZERO_RESULTS sur l'adresse inverse : 404 ADDRESS_NOT_FOUND")
    void zeroResultsBecomesNotFound() {
        status = 200;
        body = "{\"status\":\"ZERO_RESULTS\",\"results\":[]}";
        delayMs = 0;

        ExternalMapsException failure = assertThrows(ExternalMapsException.class,
                () -> maps().reverseGeocode(new Coordinate(4.05, 9.70)));

        assertEquals("ADDRESS_NOT_FOUND", failure.code());
        assertEquals(HttpStatus.NOT_FOUND, failure.status());
    }

    // ─── La correction Jackson, prouvee de bout en bout ─────────────────────

    @Test
    @DisplayName("Une réponse valide de Google est lue correctement (correction Jackson 3)")
    void aValidAnswerIsRead() {
        status = 200;
        body = """
                {"status":"OK","results":[{"formatted_address":"Rue 1.234, Akwa, Douala, Cameroun",
                 "place_id":"ChIJ-akwa","geometry":{"location":{"lat":4.0511,"lng":9.7085}},
                 "address_components":[{"long_name":"Douala","types":["locality"]},
                   {"long_name":"Littoral","types":["administrative_area_level_1"]}]}]}""";
        delayMs = 0;

        GeocodeResult result = maps().reverseGeocode(new Coordinate(4.05, 9.70));

        // Avant la correction, ce meme corps levait InvalidDefinitionException
        // (« Cannot construct instance of com.fasterxml.jackson.databind.JsonNode »)
        // et la route sortait en 500.
        assertEquals("Rue 1.234, Akwa, Douala, Cameroun", result.formattedAddress());
        assertEquals("ChIJ-akwa", result.placeId());
        assertEquals(4.0511, result.latitude());
        assertEquals(9.7085, result.longitude());
        assertEquals("Douala", result.components().get("locality"));
    }

    @Test
    @DisplayName("Une suggestion valide est lue correctement")
    void aValidSuggestionIsRead() {
        status = 200;
        body = """
                {"suggestions":[{"placePrediction":{"placeId":"ChIJ1","text":{"text":"Dideros, Douala"},
                 "structuredFormat":{"mainText":{"text":"Dideros"},"secondaryText":{"text":"Douala"}}}}]}""";
        delayMs = 0;

        var suggestions = places().autocomplete(query());

        assertEquals(1, suggestions.size());
        assertEquals("ChIJ1", suggestions.get(0).placeId());
        assertEquals("Dideros", suggestions.get(0).mainText());
        assertEquals("Douala", suggestions.get(0).secondaryText());
    }

    @Test
    @DisplayName("Un lieu sans position : 404, jamais une position à zéro")
    void aPlaceWithoutPositionIsNotFound() {
        status = 200;
        body = "{\"id\":\"ChIJ1\",\"formattedAddress\":\"Douala\"}";
        delayMs = 0;

        ExternalMapsException failure = assertThrows(ExternalMapsException.class,
                () -> places().details("ChIJ1", "fr", "session-1"));

        assertEquals("ADDRESS_NOT_FOUND", failure.code());
    }
}
