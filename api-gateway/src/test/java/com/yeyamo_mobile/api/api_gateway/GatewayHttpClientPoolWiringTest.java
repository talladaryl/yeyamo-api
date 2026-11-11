package com.yeyamo_mobile.api.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.hc.client5.http.HttpRoute;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import io.micrometer.core.instrument.MeterRegistry;

import com.yeyamo_mobile.api.api_gateway.controller.FallbackController;

/**
 * Asserts that the pool declared by {@code GatewayHttpClientConfig} is really the one
 * {@code RestClientProxyExchange} proxies through, that its gauges reach Micrometer, and that the
 * fallback names the cause it was given.
 *
 * <p>The wiring claim rests on three facts about the auto-configuration:
 * {@code GatewayServerMvcAutoConfiguration#gatewayRestClientCustomizer} takes an
 * {@code ObjectProvider<ClientHttpRequestFactory>} and calls {@code ifAvailable}; Spring Boot's
 * {@code RestClientAutoConfiguration} declares no such bean; so the single
 * {@code RestClientProxyExchange} picks up whichever factory the application supplies. Rather than
 * reflect into {@code RestClient}, the test drives real traffic through the gateway and reads the
 * route and lease counters off the injected manager — a pool that served nothing would stay empty.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayHttpClientPoolWiringTest {

    private static final String FAST_PATH = "/api/v1/countries/wiring-fast";
    private static final String SLOW_PATH = "/api/v1/countries/wiring-slow";

    private static final int MAX_TOTAL = 200;
    private static final int MAX_PER_ROUTE = 50;

    private static final Duration DOWNSTREAM_SLOW_LATENCY = Duration.ofSeconds(3);

    /** Socket timeout, far enough below {@link #SLOW_TIME_LIMIT} that the race is not a coin flip. */
    private static final String GATEWAY_READ_TIMEOUT = "400ms";

    private static final String SLOW_TIME_LIMIT = "2s";

    private static HttpServer downstream;
    private static ExecutorService downstreamExecutor;

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    @LocalServerPort
    private int gatewayPort;

    @Autowired
    private PoolingHttpClientConnectionManager gatewayConnectionManager;

    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeAll
    static void startDownstream() throws IOException {
        if (downstream != null) {
            return;
        }
        downstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        downstream.createContext("/", GatewayHttpClientPoolWiringTest::handleDownstreamRequest);
        downstreamExecutor = Executors.newCachedThreadPool();
        downstream.setExecutor(downstreamExecutor);
        downstream.start();
    }

    @AfterAll
    static void stopDownstream() {
        if (downstream != null) {
            downstream.stop(0);
            downstream = null;
        }
        if (downstreamExecutor != null) {
            downstreamExecutor.shutdownNow();
            downstreamExecutor = null;
        }
    }

    @DynamicPropertySource
    static void gatewayConfiguration(DynamicPropertyRegistry registry) {
        startDownstreamBeforeContext();
        registerRoute(registry, 0, "wiring-fast", FAST_PATH, "wiringFastCircuit");
        registerRoute(registry, 1, "wiring-slow", SLOW_PATH, "wiringSlowCircuit");

        registry.add("resilience4j.timelimiter.instances.wiringFastCircuit.timeout-duration", () -> "2s");
        registry.add("resilience4j.timelimiter.instances.wiringSlowCircuit.timeout-duration", () -> SLOW_TIME_LIMIT);
        registry.add("resilience4j.circuitbreaker.instances.wiringSlowCircuit.minimum-number-of-calls", () -> "100");
        registry.add("resilience4j.circuitbreaker.instances.wiringSlowCircuit.sliding-window-size", () -> "100");

        registry.add("yeyamo.gateway.httpclient.max-total", () -> String.valueOf(MAX_TOTAL));
        registry.add("yeyamo.gateway.httpclient.max-per-route", () -> String.valueOf(MAX_PER_ROUTE));
        registry.add("yeyamo.gateway.httpclient.read-timeout", () -> GATEWAY_READ_TIMEOUT);
    }

    /** See the equivalent note in {@code GatewayConnectionPoolRegressionTest}. */
    @BeforeEach
    void warmUpProxyClient() {
        try {
            call(FAST_PATH, "wiring-warmup-" + System.nanoTime());
        }
        catch (Exception ignored) {
            // Cold-start noise must not mask the assertions below.
        }
    }

    @Test
    void proxyExchangeUsesTheGatewayOwnedConnectionPool() throws Exception {
        HttpResponse<String> response = call(FAST_PATH, "wiring-proof");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("available");

        int downstreamPort = downstream.getAddress().getPort();
        HttpRoute downstreamRoute = gatewayConnectionManager.getRoutes().stream()
                .filter(route -> route.getTargetHost().getPort() == downstreamPort)
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "the gateway-owned pool never served the proxied call; routes seen: "
                                + gatewayConnectionManager.getRoutes()));

        assertThat(gatewayConnectionManager.getStats(downstreamRoute).getAvailable())
                .as("the connection must be back in the pool once the response has been written")
                .isPositive();

        // The configured ceilings reached the pool rather than the HttpClient5 defaults of 25 / 5.
        assertThat(gatewayConnectionManager.getTotalStats().getMax()).isEqualTo(MAX_TOTAL);
        assertThat(gatewayConnectionManager.getMaxPerRoute(downstreamRoute)).isEqualTo(MAX_PER_ROUTE);
    }

    @Test
    void publishesConnectionPoolGaugesToMicrometer() throws Exception {
        call(FAST_PATH, "wiring-metrics");

        assertThat(meterRegistry.find("httpcomponents.httpclient.pool.total.connections")
                .tag("httpclient", "gateway-proxy")
                .tag("state", "leased")
                .gauge())
                .as("leased gauge").isNotNull();
        assertThat(meterRegistry.find("httpcomponents.httpclient.pool.total.connections")
                .tag("httpclient", "gateway-proxy")
                .tag("state", "available")
                .gauge())
                .as("available gauge").isNotNull();
        assertThat(meterRegistry.find("httpcomponents.httpclient.pool.total.pending")
                .tag("httpclient", "gateway-proxy")
                .gauge())
                .as("pending gauge").isNotNull();

        assertThat(meterRegistry.get("httpcomponents.httpclient.pool.total.max")
                .tag("httpclient", "gateway-proxy")
                .gauge()
                .value())
                .as("published ceiling must be the configured one, not the HttpClient5 default of 25")
                .isEqualTo((double) MAX_TOTAL);
        assertThat(meterRegistry.get("httpcomponents.httpclient.pool.route.max.default")
                .tag("httpclient", "gateway-proxy")
                .gauge()
                .value())
                .as("per-route ceiling, not the HttpClient5 default of 5")
                .isEqualTo((double) MAX_PER_ROUTE);
    }

    @Test
    void fallbackNamesTheUpstreamReadTimeoutRatherThanAnOpaqueCancellation() throws Exception {
        HttpResponse<String> response = call(SLOW_PATH, "wiring-reason");

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body()).contains("\"code\":\"SERVICE_UNAVAILABLE\"");
        // The socket timeout fires below the TimeLimiter budget, so HttpClient5 aborts the exchange
        // and the gateway can name the cause instead of reporting a bare cancellation.
        assertThat(response.headers().firstValue(FallbackController.FALLBACK_REASON_HEADER))
                .hasValue("UPSTREAM_READ_TIMEOUT");
        assertThat(response.body()).contains("\"reason\":\"UPSTREAM_READ_TIMEOUT\"");
    }

    private HttpResponse<String> call(String path, String correlationId) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + gatewayPort + path))
                .header("X-Correlation-ID", correlationId)
                .timeout(Duration.ofSeconds(20))
                .GET()
                .build();
        return HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static void registerRoute(DynamicPropertyRegistry registry, int index, String routeId, String path,
            String circuitId) {
        String prefix = "spring.cloud.gateway.server.webmvc.routes[" + index + "].";
        registry.add(prefix + "id", () -> routeId);
        registry.add(prefix + "uri", GatewayHttpClientPoolWiringTest::downstreamUri);
        registry.add(prefix + "predicates[0]", () -> "Path=" + path);
        registry.add(prefix + "filters[0].name", () -> "CircuitBreaker");
        registry.add(prefix + "filters[0].args.id", () -> circuitId);
        registry.add(prefix + "filters[0].args.fallbackPath", () -> "/fallback/" + routeId);
    }

    private static String downstreamUri() {
        return "http://127.0.0.1:" + downstream.getAddress().getPort();
    }

    private static void startDownstreamBeforeContext() {
        try {
            startDownstream();
        }
        catch (IOException exception) {
            throw new IllegalStateException("Unable to start downstream test server", exception);
        }
    }

    private static void handleDownstreamRequest(HttpExchange exchange) throws IOException {
        if (exchange.getRequestURI().getPath().contains("wiring-slow")) {
            try {
                Thread.sleep(DOWNSTREAM_SLOW_LATENCY.toMillis());
            }
            catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                exchange.close();
                return;
            }
        }
        byte[] body = "available".getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream stream = exchange.getResponseBody()) {
            stream.write(body);
        }
    }
}
