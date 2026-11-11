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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Non-regression test for the HttpClient5 connection-pool exhaustion caused by
 * {@code RestClientProxyExchange.exchange(fn, false)}: when the Resilience4j TimeLimiter cancels the
 * worker thread while a connection is leased, the {@code ServerResponse} is never written and the
 * connection is never returned to the pool.
 *
 * <p>With the HttpClient5 defaults (maxTotal 25, defaultMaxPerRoute 5, infinite socket timeout) a
 * handful of timeouts on one route permanently exhausts that route and every later request blocks in
 * {@code PoolingHttpClientConnectionManager$3.get} — including requests to healthy endpoints served
 * by the same host:port.
 *
 * <p>Deliberately black-box: it injects nothing from {@code GatewayHttpClientConfig} and only drives
 * the gateway over HTTP, so it fails on the unfixed gateway instead of failing to start. The wiring
 * and the metrics are asserted separately by {@code GatewayHttpClientPoolWiringTest}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayConnectionPoolRegressionTest {

    /** Must be greater than the HttpClient5 default {@code defaultMaxPerRoute} of 5. */
    private static final int TIMED_OUT_CALLS = 8;

    private static final String SLOW_PATH = "/api/v1/countries/pool-slow";
    private static final String FAST_PATH = "/api/v1/countries/pool-fast";

    /** Downstream latency for {@link #SLOW_PATH}, far above the route TimeLimiter budget. */
    private static final Duration DOWNSTREAM_SLOW_LATENCY = Duration.ofSeconds(3);

    /** TimeLimiter budget of the slow route. */
    private static final String SLOW_TIME_LIMIT = "600ms";

    /** Socket timeout of the gateway pool: strictly below {@link #SLOW_TIME_LIMIT}. */
    private static final String GATEWAY_READ_TIMEOUT = "400ms";

    /**
     * TimeLimiter budget of the fast route. Generous on purpose: if the pool is exhausted the fast
     * call blocks on connection lease and this is what bounds the wait, so the assertion below fails
     * on latency rather than hanging for the 3 minute HttpClient5 default.
     */
    private static final String FAST_TIME_LIMIT = "2s";

    private static final Duration FAST_CALL_BUDGET = Duration.ofMillis(500);

    private static HttpServer downstream;
    private static ExecutorService downstreamExecutor;

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    @LocalServerPort
    private int gatewayPort;

    @BeforeAll
    static void startDownstream() throws IOException {
        if (downstream != null) {
            return;
        }
        downstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        downstream.createContext("/", GatewayConnectionPoolRegressionTest::handleDownstreamRequest);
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

        // Both routes target the same scheme://host:port, therefore the same HttpClient5 route and
        // the same per-route connection budget. That is the whole point of the test.
        registerRoute(registry, 0, "pool-slow", SLOW_PATH, "poolSlowCircuit");
        registerRoute(registry, 1, "pool-fast", FAST_PATH, "poolFastCircuit");

        registry.add("resilience4j.timelimiter.instances.poolSlowCircuit.timeout-duration", () -> SLOW_TIME_LIMIT);
        registry.add("resilience4j.timelimiter.instances.poolFastCircuit.timeout-duration", () -> FAST_TIME_LIMIT);

        // Keep both breakers closed for the whole test: we are measuring pool behaviour, not
        // circuit-breaker state. Without this the fast route could answer from an open circuit and
        // hide the exhaustion.
        for (String instance : List.of("poolSlowCircuit", "poolFastCircuit")) {
            registry.add("resilience4j.circuitbreaker.instances." + instance + ".sliding-window-size", () -> "100");
            registry.add("resilience4j.circuitbreaker.instances." + instance + ".minimum-number-of-calls",
                    () -> "100");
        }

        // Gateway HTTP client pool. These keys are ignored by the unfixed gateway (no binding
        // exists), which is exactly why this test fails before the fix.
        registry.add("yeyamo.gateway.httpclient.max-total", () -> "200");
        registry.add("yeyamo.gateway.httpclient.max-per-route", () -> "50");
        registry.add("yeyamo.gateway.httpclient.connection-request-timeout", () -> "1s");
        registry.add("yeyamo.gateway.httpclient.connect-timeout", () -> "2s");
        registry.add("yeyamo.gateway.httpclient.read-timeout", () -> GATEWAY_READ_TIMEOUT);
        registry.add("yeyamo.gateway.httpclient.time-to-live", () -> "5m");
        registry.add("yeyamo.gateway.httpclient.validate-after-inactivity", () -> "2s");
        registry.add("yeyamo.gateway.httpclient.evict-idle-connections", () -> "30s");
    }

    /**
     * The first proxied call of the JVM pays a one-off cost — TCP connect plus HttpClient5 and
     * RestClient class initialisation — measured at around 300ms. Left to chance it lands on
     * whichever test method JUnit happens to run first and blows that method's deadline, so it is
     * paid here instead, before every test, and not asserted on.
     */
    @BeforeEach
    void warmUpProxyClient() {
        try {
            call(FAST_PATH, "pool-warmup-" + System.nanoTime());
        }
        catch (Exception ignored) {
            // A cold-start failure must not mask the assertions of the test that follows.
        }
    }

    @Test
    void healthyRouteStaysReachableAfterRepeatedTimeoutsOnTheSameHost() throws Exception {
        // Prove the happy path works before any timeout.
        HttpResponse<String> warmup = call(FAST_PATH, "pool-baseline");
        assertThat(warmup.statusCode()).as("fast route before any timeout").isEqualTo(200);
        assertThat(warmup.body()).isEqualTo("available");

        // Saturate the route with concurrent calls that all exceed the TimeLimiter budget.
        List<HttpResponse<String>> timedOut = callConcurrently(SLOW_PATH, TIMED_OUT_CALLS);
        assertThat(timedOut)
                .as("every slow call must be cut short by the gateway, not by the client")
                .hasSize(TIMED_OUT_CALLS)
                .allSatisfy(response -> assertThat(response.statusCode()).isEqualTo(503));

        // The healthy endpoint lives on the same host:port, so it shares the HttpClient5 route.
        // If the timed-out exchanges orphaned their connections, this call blocks on connection
        // lease and either times out into the fallback or answers far too late.
        long startNanos = System.nanoTime();
        HttpResponse<String> afterTimeouts = call(FAST_PATH, "pool-after-timeouts");
        Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);

        assertThat(afterTimeouts.statusCode())
                .as("fast route after %d timeouts on the same host (connection pool exhausted?)", TIMED_OUT_CALLS)
                .isEqualTo(200);
        assertThat(afterTimeouts.body()).isEqualTo("available");
        assertThat(elapsed)
                .as("fast route latency after %d timeouts — blocking here means the pool is starved",
                        TIMED_OUT_CALLS)
                .isLessThan(FAST_CALL_BUDGET);
    }

    private List<HttpResponse<String>> callConcurrently(String path, int count) throws Exception {
        ExecutorService clients = Executors.newFixedThreadPool(count);
        try {
            CountDownLatch startGate = new CountDownLatch(1);
            List<Future<HttpResponse<String>>> futures = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                String correlationId = "pool-slow-" + i;
                futures.add(clients.submit(() -> {
                    startGate.await();
                    return call(path, correlationId);
                }));
            }
            startGate.countDown();

            List<HttpResponse<String>> responses = new ArrayList<>(count);
            for (Future<HttpResponse<String>> future : futures) {
                responses.add(future.get(30, TimeUnit.SECONDS));
            }
            return responses;
        }
        finally {
            clients.shutdownNow();
        }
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
        registry.add(prefix + "uri", GatewayConnectionPoolRegressionTest::downstreamUri);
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
        if (exchange.getRequestURI().getPath().contains("pool-slow")) {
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
