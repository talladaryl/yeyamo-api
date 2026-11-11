package com.yeyamo_mobile.api.api_gateway.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Connection-pool and timeout settings for the HttpClient5 instance used by the gateway proxy
 * ({@code RestClientProxyExchange}).
 *
 * <p>Without these settings Spring Boot builds the pool from the raw HttpClient5 defaults, which are
 * unusable for an edge gateway fronting ~40 services: 25 connections in total, 5 per route, a three
 * minute wait for a connection lease, a three minute connect timeout and no socket timeout at all.
 *
 * @see GatewayHttpClientConfig
 */
@ConfigurationProperties(prefix = GatewayHttpClientProperties.PREFIX)
public class GatewayHttpClientProperties {

    public static final String PREFIX = "yeyamo.gateway.httpclient";

    /** Total number of pooled connections across every downstream route. HttpClient5 default: 25. */
    private int maxTotal = 200;

    /**
     * Pooled connections per route, a route being one {@code scheme://host:port} — in practice one
     * service instance resolved by Eureka. HttpClient5 default: 5.
     */
    private int maxPerRoute = 50;

    /**
     * How long a request waits for a free connection from the pool before failing. HttpClient5
     * default: 3 minutes, which turns a saturated pool into an outage because the Resilience4j
     * TimeLimiter cancels the worker long before HttpClient5 gives up.
     */
    private Duration connectionRequestTimeout = Duration.ofSeconds(1);

    /** TCP connect timeout. HttpClient5 default: 3 minutes. */
    private Duration connectTimeout = Duration.ofSeconds(2);

    /**
     * Socket read timeout. HttpClient5 default: none (infinite).
     *
     * <p>Must stay strictly below {@code resilience4j.timelimiter} {@code timeout-duration}. That
     * ordering is what prevents the connection leak: HttpClient5 aborts the exchange itself and
     * releases the connection, instead of the TimeLimiter cancelling the worker thread and orphaning
     * a leased connection that {@code RestClientProxyExchange.exchange(fn, false)} never closes.
     */
    private Duration readTimeout = Duration.ofMillis(4500);

    /** Maximum lifetime of a pooled connection, regardless of activity. */
    private Duration timeToLive = Duration.ofMinutes(5);

    /** Re-validate a pooled connection that has been idle for longer than this before reusing it. */
    private Duration validateAfterInactivity = Duration.ofSeconds(2);

    /**
     * Background eviction of connections idle for longer than this. Set to zero to disable.
     *
     * <p>Note this reclaims <em>pooled</em> connections only. It cannot reclaim a connection that is
     * still checked out, so it mitigates stale-connection churn, not the leak itself.
     */
    private Duration evictIdleConnections = Duration.ofSeconds(30);

    /**
     * Whether HttpClient5 may replay a request after a recoverable I/O error. Disabled by default: a
     * gateway must not silently duplicate a non-idempotent downstream call, and each replay consumes
     * a second connection from an already contended pool.
     */
    private boolean automaticRetries = false;

    /** Whether to publish pool gauges (leased, available, pending, max) to Micrometer. */
    private boolean metricsEnabled = true;

    public int getMaxTotal() {
        return this.maxTotal;
    }

    public void setMaxTotal(int maxTotal) {
        this.maxTotal = maxTotal;
    }

    public int getMaxPerRoute() {
        return this.maxPerRoute;
    }

    public void setMaxPerRoute(int maxPerRoute) {
        this.maxPerRoute = maxPerRoute;
    }

    public Duration getConnectionRequestTimeout() {
        return this.connectionRequestTimeout;
    }

    public void setConnectionRequestTimeout(Duration connectionRequestTimeout) {
        this.connectionRequestTimeout = connectionRequestTimeout;
    }

    public Duration getConnectTimeout() {
        return this.connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getReadTimeout() {
        return this.readTimeout;
    }

    public void setReadTimeout(Duration readTimeout) {
        this.readTimeout = readTimeout;
    }

    public Duration getTimeToLive() {
        return this.timeToLive;
    }

    public void setTimeToLive(Duration timeToLive) {
        this.timeToLive = timeToLive;
    }

    public Duration getValidateAfterInactivity() {
        return this.validateAfterInactivity;
    }

    public void setValidateAfterInactivity(Duration validateAfterInactivity) {
        this.validateAfterInactivity = validateAfterInactivity;
    }

    public Duration getEvictIdleConnections() {
        return this.evictIdleConnections;
    }

    public void setEvictIdleConnections(Duration evictIdleConnections) {
        this.evictIdleConnections = evictIdleConnections;
    }

    public boolean isAutomaticRetries() {
        return this.automaticRetries;
    }

    public void setAutomaticRetries(boolean automaticRetries) {
        this.automaticRetries = automaticRetries;
    }

    public boolean isMetricsEnabled() {
        return this.metricsEnabled;
    }

    public void setMetricsEnabled(boolean metricsEnabled) {
        this.metricsEnabled = metricsEnabled;
    }
}
