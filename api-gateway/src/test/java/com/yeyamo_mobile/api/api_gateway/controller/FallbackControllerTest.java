package com.yeyamo_mobile.api.api_gateway.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.SocketTimeoutException;
import java.util.Map;
import java.util.concurrent.TimeoutException;

import org.apache.hc.client5.http.ConnectTimeoutException;
import org.apache.hc.core5.http.ConnectionRequestTimeoutException; 
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.cloud.gateway.server.mvc.common.MvcUtils;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.web.client.ResourceAccessException;
import org.junit.jupiter.api.extension.ExtendWith;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;

import com.yeyamo_mobile.api.api_gateway.filter.CorrelationIdFilter;

import jakarta.servlet.RequestDispatcher;

@ExtendWith(OutputCaptureExtension.class)
class FallbackControllerTest {

    @Test
    void preservesPublicFallbackContractWhenCircuitBreakerProvidesFailureContext() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/auth/login");
        request.addHeader(CorrelationIdFilter.HEADER, "gateway-test-123");
        request.setAttribute(MvcUtils.CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR, new TimeoutException("backend timeout"));
        request.setAttribute(CorrelationIdFilter.START_NANOS_ATTRIBUTE, System.nanoTime() - 1_000_000L);

        var response = new FallbackController().unavailable("auth-service", request);

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody())
                .containsOnlyKeys("code", "reason", "message", "service", "timestamp", "correlationId")
                .containsEntry("code", "SERVICE_UNAVAILABLE")
                .containsEntry("message", "Le service demandé est temporairement indisponible")
                .containsEntry("service", "auth-service")
                .containsEntry("correlationId", "gateway-test-123");
    }

    @Test
    void reportsTimeLimiterTimeoutAsAReasonAndHeader() {
        var response = fallbackFor(new TimeoutException("backend timeout"));

        assertThat(response.getBody()).containsEntry("reason", "TIME_LIMITER_TIMEOUT");
        assertThat(response.getHeaders().getFirst(FallbackController.FALLBACK_REASON_HEADER))
                .isEqualTo("TIME_LIMITER_TIMEOUT");
    }

    @Test
    void reportsOpenCircuitDistinctlyFromTimeout() {
        CircuitBreaker breaker = CircuitBreaker.of("authService", CircuitBreakerConfig.custom()
                .minimumNumberOfCalls(1)
                .slidingWindowSize(1)
                .failureRateThreshold(1)
                .build());
        breaker.transitionToOpenState();

        var response = fallbackFor(CallNotPermittedException.createCallNotPermittedException(breaker));

        assertThat(response.getBody()).containsEntry("reason", "CIRCUIT_OPEN");
        assertThat(response.getHeaders().getFirst(FallbackController.FALLBACK_REASON_HEADER))
                .isEqualTo("CIRCUIT_OPEN");
    }

    @Test
    void reportsPoolExhaustionDistinctlyFromABackendTimeout() {
        // How a starved gateway pool surfaces: the downstream was never contacted.
        var response = fallbackFor(new ResourceAccessException("I/O error",
                new ConnectionRequestTimeoutException("Timeout while requesting a connection from the pool")));

        assertThat(response.getBody()).containsEntry("reason", "CONNECTION_POOL_EXHAUSTED");
        assertThat(response.getHeaders().getFirst(FallbackController.FALLBACK_REASON_HEADER))
                .isEqualTo("CONNECTION_POOL_EXHAUSTED");
    }

    @Test
    void reportsUpstreamReadTimeoutDistinctlyFromTheTimeLimiter() {
        var response = fallbackFor(new ResourceAccessException("I/O error", new SocketTimeoutException("Read timed out")));

        assertThat(response.getBody()).containsEntry("reason", "UPSTREAM_READ_TIMEOUT");
    }

    @Test
    void reportsConnectFailureDistinctlyFromAReadTimeout() {
        var response = fallbackFor(new ResourceAccessException("I/O error",
                new ConnectTimeoutException("connect timed out", null)));

        assertThat(response.getBody()).containsEntry("reason", "CONNECT_FAILURE");
    }

    @Test
    void logsTheRouteIdResolvedFromTheGatewayAttributes(CapturedOutput output) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/fallback/auth-service");
        request.setAttribute(MvcUtils.GATEWAY_ROUTE_ID_ATTR, "auth-service-route");
        request.setAttribute(RequestDispatcher.FORWARD_REQUEST_URI, "/api/v1/auth/login");
        request.setAttribute(MvcUtils.CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR, new TimeoutException("timeout"));

        new FallbackController().unavailable("auth-service", request);

        assertThat(output.toString()).contains("route=auth-service-route")
                .contains("path=/api/v1/auth/login");
    }

    @Test
    void fallsBackToThePathSegmentWhenNoRouteAttributeSurvivedTheForward(CapturedOutput output) {
        var response = fallbackFor(new TimeoutException("timeout"));

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(output.toString()).contains("route=auth-service");
    }

    private ResponseEntity<Map<String, Object>> fallbackFor(Throwable failure) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/fallback/auth-service");
        request.addHeader(CorrelationIdFilter.HEADER, "gateway-test-123");
        request.setAttribute(MvcUtils.CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR, failure);
        return new FallbackController().unavailable("auth-service", request);
    }

    @Test
    void doesNotLogFailureMessagesOrSecrets(CapturedOutput output) {
        String secret = "Bearer test-secret-that-must-not-be-logged";
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/auth/login");
        request.addHeader(CorrelationIdFilter.HEADER, "gateway-test-secret-safe");
        request.setAttribute(MvcUtils.CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR, new TimeoutException(secret));

        new FallbackController().unavailable("auth-service", request);

        assertThat(output.toString()).contains("exceptionType=TimeoutException")
                .doesNotContain(secret)
                .doesNotContain("Authorization")
                .doesNotContain("password");
    }
}
