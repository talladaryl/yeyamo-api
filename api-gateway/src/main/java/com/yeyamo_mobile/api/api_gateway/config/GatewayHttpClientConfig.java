package com.yeyamo_mobile.api.api_gateway.config;

import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.pool.PoolConcurrencyPolicy;
import org.apache.hc.core5.pool.PoolReusePolicy;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;

import io.micrometer.core.instrument.binder.MeterBinder;
import io.micrometer.core.instrument.binder.httpcomponents.hc5.PoolingHttpClientConnectionManagerMetricsBinder;

/**
 * Owns the HTTP client used by the gateway proxy instead of inheriting the HttpClient5 defaults.
 *
 * <p>The proxy client is assembled by Spring Boot and Spring Cloud Gateway as follows:
 *
 * <ol>
 * <li>{@code GatewayServerMvcAutoConfiguration#restClientProxyExchange} builds the single
 * {@code RestClientProxyExchange} from the auto-configured {@code RestClient.Builder}.</li>
 * <li>{@code GatewayServerMvcAutoConfiguration#gatewayRestClientCustomizer} is a
 * {@code RestClientCustomizer} taking an {@code ObjectProvider<ClientHttpRequestFactory>} and
 * calling {@code ifAvailable(builder::requestFactory)}.</li>
 * <li>Spring Boot declares no {@code ClientHttpRequestFactory} bean of its own
 * ({@code RestClientAutoConfiguration} only exposes a builder), so that {@code ifAvailable} is a
 * no-op until this class provides one — at which point the gateway proxy uses this pool.</li>
 * </ol>
 *
 * <p>{@code GatewayConnectionPoolRegressionTest} asserts the wiring end to end by driving traffic
 * through the gateway and reading the leased count straight off the manager built here.
 *
 * <p>Timeout ordering matters more than the pool sizes. The gateway must lose the race against
 * itself: {@code readTimeout} is set below the Resilience4j TimeLimiter budget so HttpClient5 aborts
 * a slow exchange and returns the connection, rather than letting the TimeLimiter cancel the worker
 * thread and orphan a connection that {@code RestClientProxyExchange.exchange(fn, false)} never
 * closes.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GatewayHttpClientProperties.class)
public class GatewayHttpClientConfig {

    private static final Logger log = LoggerFactory.getLogger(GatewayHttpClientConfig.class);

    @Bean
    PoolingHttpClientConnectionManager gatewayConnectionManager(GatewayHttpClientProperties properties) {
        ConnectionConfig connectionConfig = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofMilliseconds(properties.getConnectTimeout().toMillis()))
                .setSocketTimeout(Timeout.ofMilliseconds(properties.getReadTimeout().toMillis()))
                .setTimeToLive(TimeValue.ofMilliseconds(properties.getTimeToLive().toMillis()))
                .setValidateAfterInactivity(
                        TimeValue.ofMilliseconds(properties.getValidateAfterInactivity().toMillis()))
                .build();

        PoolingHttpClientConnectionManager connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnTotal(properties.getMaxTotal())
                .setMaxConnPerRoute(properties.getMaxPerRoute())
                .setDefaultConnectionConfig(connectionConfig)
                // STRICT keeps the configured per-route ceiling an actual ceiling; LAX trades it for
                // throughput, which is the opposite of what we need here.
                .setPoolConcurrencyPolicy(PoolConcurrencyPolicy.STRICT)
                .setConnPoolPolicy(PoolReusePolicy.LIFO)
                .build();

        log.info(
                "gateway_httpclient_pool_configured maxTotal={} maxPerRoute={} connectionRequestTimeout={} "
                        + "connectTimeout={} readTimeout={} timeToLive={} validateAfterInactivity={} "
                        + "evictIdleConnections={} automaticRetries={}",
                properties.getMaxTotal(), properties.getMaxPerRoute(), properties.getConnectionRequestTimeout(),
                properties.getConnectTimeout(), properties.getReadTimeout(), properties.getTimeToLive(),
                properties.getValidateAfterInactivity(), properties.getEvictIdleConnections(),
                properties.isAutomaticRetries());

        return connectionManager;
    }

    @Bean(destroyMethod = "close")
    CloseableHttpClient gatewayHttpClient(PoolingHttpClientConnectionManager connectionManager,
            GatewayHttpClientProperties properties) {
        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectionRequestTimeout(
                        Timeout.ofMilliseconds(properties.getConnectionRequestTimeout().toMillis()))
                .setResponseTimeout(Timeout.ofMilliseconds(properties.getReadTimeout().toMillis()))
                // The gateway forwards client redirects instead of following them itself.
                .setRedirectsEnabled(false)
                .build();

        HttpClientBuilder builder = HttpClientBuilder.create()
                .setConnectionManager(connectionManager)
                // The manager is a bean with its own lifecycle; the client must not close it.
                .setConnectionManagerShared(true)
                .setDefaultRequestConfig(requestConfig);

        if (!properties.isAutomaticRetries()) {
            builder.disableAutomaticRetries();
        }
        if (!properties.getEvictIdleConnections().isZero() && !properties.getEvictIdleConnections().isNegative()) {
            builder.evictExpiredConnections();
            builder.evictIdleConnections(
                    TimeValue.ofMilliseconds(properties.getEvictIdleConnections().toMillis()));
        }

        return builder.build();
    }

    /**
     * Picked up by {@code GatewayServerMvcAutoConfiguration#gatewayRestClientCustomizer} and applied
     * to the {@code RestClient.Builder} that backs {@code RestClientProxyExchange}.
     *
     * <p>No timeout is set on the factory itself: both {@code setConnectionRequestTimeout} and
     * {@code setReadTimeout} would be merged over the {@code RequestConfig} configured above by
     * {@code HttpComponentsClientHttpRequestFactory#mergeRequestConfig}. Leaving them unset keeps a
     * single source of truth in HttpClient5.
     */
    @Bean
    ClientHttpRequestFactory gatewayClientHttpRequestFactory(CloseableHttpClient gatewayHttpClient) {
        return new HttpComponentsClientHttpRequestFactory(gatewayHttpClient);
    }

    @Bean
    @ConditionalOnProperty(prefix = GatewayHttpClientProperties.PREFIX, name = "metrics-enabled",
            matchIfMissing = true)
    MeterBinder gatewayConnectionPoolMetrics(PoolingHttpClientConnectionManager connectionManager) {
        // Publishes httpcomponents.httpclient.pool.total.connections{state=leased|available},
        // httpcomponents.httpclient.pool.total.pending, httpcomponents.httpclient.pool.total.max and
        // httpcomponents.httpclient.pool.route.max.default, tagged httpclient=gateway-proxy.
        return new PoolingHttpClientConnectionManagerMetricsBinder(connectionManager, "gateway-proxy");
    }
}
