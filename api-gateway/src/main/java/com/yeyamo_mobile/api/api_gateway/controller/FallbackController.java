package com.yeyamo_mobile.api.api_gateway.controller;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeoutException;

import org.apache.hc.client5.http.ConnectTimeoutException;
import org.apache.hc.client5.http.HttpHostConnectException;
import org.apache.hc.core5.http.ConnectionRequestTimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.cloud.gateway.server.mvc.common.MvcUtils;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import com.yeyamo_mobile.api.api_gateway.filter.CorrelationIdFilter;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;

@RestController
public class FallbackController {

    /**
     * Diagnostic header carrying the fallback cause. The JSON {@code code} stays
     * {@code SERVICE_UNAVAILABLE} so the mobile contract is unchanged; the cause is exposed here and
     * in the {@code reason} body field.
     */
    public static final String FALLBACK_REASON_HEADER = "X-Gateway-Fallback-Reason";

    private static final Logger log = LoggerFactory.getLogger(FallbackController.class);

    /** Why a route fell back. Ordered from most specific to least. */
    enum FallbackReason {

        /** The breaker is open and short-circuited the call without touching the downstream. */
        CIRCUIT_OPEN("OPEN"),

        /**
         * No connection could be leased from the gateway pool within
         * {@code yeyamo.gateway.httpclient.connection-request-timeout}. The downstream was never
         * contacted: the gateway itself is the bottleneck.
         */
        CONNECTION_POOL_EXHAUSTED("EXECUTION_FAILURE"),

        /** TCP connect failed or timed out — wrong address, or the instance is down. */
        CONNECT_FAILURE("EXECUTION_FAILURE"),

        /** The downstream accepted the connection but did not answer within the socket timeout. */
        UPSTREAM_READ_TIMEOUT("EXECUTION_FAILURE"),

        /**
         * The Resilience4j TimeLimiter cancelled the worker. Seeing this rather than
         * {@link #UPSTREAM_READ_TIMEOUT} means the socket timeout is not below the TimeLimiter
         * budget, which is the configuration that leaks connections.
         */
        TIME_LIMITER_TIMEOUT("TIME_LIMITER_TIMEOUT"),

        /** The downstream answered, but with a failure the circuit breaker counts. */
        UPSTREAM_ERROR("EXECUTION_FAILURE"),

        /** No exception was recorded on the request. */
        UNKNOWN("UNKNOWN");

        /**
         * Legacy {@code circuitState} log value, kept so existing log-based alerting and assertions
         * keep matching.
         */
        private final String circuitState;

        FallbackReason(String circuitState) {
            this.circuitState = circuitState;
        }

        String circuitState() {
            return this.circuitState;
        }
    }

    @RequestMapping("/fallback/{service}")
    public ResponseEntity<Map<String, Object>> unavailable(
            @PathVariable String service,
            HttpServletRequest request) {
        Throwable failure = failure(request);
        FallbackReason reason = reason(failure);
        String correlationId = value(request.getHeader(CorrelationIdFilter.HEADER));

        log.warn(
                "Gateway fallback service={} route={} path={} correlationId={} reason={} exceptionType={} "
                        + "rootCauseType={} elapsedMs={} circuitState={}",
                service,
                routeId(request, service),
                originalPath(request),
                correlationId,
                reason,
                type(failure),
                type(rootCause(failure)),
                elapsedMillis(request),
                reason.circuitState());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "SERVICE_UNAVAILABLE");
        body.put("reason", reason.name());
        body.put("message", "Le service demandé est temporairement indisponible");
        body.put("service", service);
        body.put("timestamp", Instant.now().toString());
        body.put("correlationId", correlationId);

        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(FALLBACK_REASON_HEADER, reason.name())
                .body(body);
    }

    /**
     * Classifies the failure by scanning the whole cause chain, because the interesting exception is
     * usually wrapped — a pool lease timeout arrives as
     * {@code ResourceAccessException -> ConnectionRequestTimeoutException}, and a TimeLimiter
     * cancellation as {@code TimeoutException} at the top.
     */
    private FallbackReason reason(Throwable failure) {
        if (failure == null) {
            return FallbackReason.UNKNOWN;
        }
        boolean sawIoFailure = false;
        for (Throwable current = failure; current != null; current = nextCause(current)) {
            if (current instanceof CallNotPermittedException) {
                return FallbackReason.CIRCUIT_OPEN;
            }
            if (current instanceof ConnectionRequestTimeoutException) {
                return FallbackReason.CONNECTION_POOL_EXHAUSTED;
            }
            // ConnectTimeoutException extends SocketTimeoutException, so it must be tested first.
            if (current instanceof ConnectTimeoutException || current instanceof HttpHostConnectException) {
                return FallbackReason.CONNECT_FAILURE;
            }
            if (current instanceof SocketTimeoutException) {
                return FallbackReason.UPSTREAM_READ_TIMEOUT;
            }
            if (current instanceof TimeoutException) {
                return FallbackReason.TIME_LIMITER_TIMEOUT;
            }
            if (current instanceof IOException) {
                sawIoFailure = true;
            }
        }
        return sawIoFailure ? FallbackReason.CONNECT_FAILURE : FallbackReason.UPSTREAM_ERROR;
    }

    private Throwable failure(HttpServletRequest request) {
        Object attribute = request.getAttribute(MvcUtils.CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR);
        return attribute instanceof Throwable throwable ? throwable : null;
    }

    /**
     * Resolves the gateway route id across the servlet forward into {@code /fallback/**}.
     *
     * <p>{@code MvcUtils} keeps route metadata both as a servlet attribute and inside the
     * {@code GATEWAY_ATTRIBUTES_ATTR} map, and which of the two survives the forward depends on how
     * the route was declared. Both are tried, then the fallback path segment, which equals the route
     * id by the {@code fallbackPath=/fallback/<routeId>} convention used in the gateway
     * configuration.
     */
    private String routeId(HttpServletRequest request, String service) {
        Object direct = request.getAttribute(MvcUtils.GATEWAY_ROUTE_ID_ATTR);
        if (direct != null) {
            return direct.toString();
        }
        Object attributes = request.getAttribute(MvcUtils.GATEWAY_ATTRIBUTES_ATTR);
        if (attributes instanceof Map<?, ?> gatewayAttributes) {
            Object fromMap = gatewayAttributes.get(MvcUtils.GATEWAY_ROUTE_ID_ATTR);
            if (fromMap != null) {
                return fromMap.toString();
            }
        }
        return service;
    }

    /** The URI the client actually called, as seen before the forward into the fallback. */
    private String originalPath(HttpServletRequest request) {
        Object forwarded = request.getAttribute(RequestDispatcher.FORWARD_REQUEST_URI);
        return forwarded != null ? forwarded.toString() : value(request.getRequestURI());
    }

    private Throwable nextCause(Throwable throwable) {
        Throwable cause = throwable.getCause();
        return cause == throwable ? null : cause;
    }

    private Throwable rootCause(Throwable failure) {
        if (failure == null) {
            return null;
        }
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root;
    }

    private String type(Throwable throwable) {
        return throwable == null ? "unknown" : throwable.getClass().getSimpleName();
    }

    private long elapsedMillis(HttpServletRequest request) {
        Object started = request.getAttribute(CorrelationIdFilter.START_NANOS_ATTRIBUTE);
        if (!(started instanceof Long startNanos)) {
            return -1L;
        }
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private String value(Object value) {
        return value == null ? "" : value.toString();
    }
}
