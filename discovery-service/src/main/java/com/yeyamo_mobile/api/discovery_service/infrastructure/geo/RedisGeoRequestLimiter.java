package com.yeyamo_mobile.api.discovery_service.infrastructure.geo;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.discovery_service.application.geo.GeoLimitReachedException;
import com.yeyamo_mobile.api.discovery_service.application.port.GeoRequestLimiterPort;

/**
 * Two budgets: one per caller and per minute against abuse, one global and per day against the bill.
 *
 * <p>Counters live in Redis so every instance shares them. When Redis is unreachable the limiter
 * falls back to per-instance counters rather than letting the provider bill run free.
 */
@Component
public class RedisGeoRequestLimiter implements GeoRequestLimiterPort {
    private static final Logger log = LoggerFactory.getLogger(RedisGeoRequestLimiter.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);
    private static final int MAX_LOCAL_KEYS = 20000;

    private final StringRedisTemplate redis;
    private final long userRequestsPerMinute;
    private final long dailyRequestLimit;
    private final long routeUserRequestsPerMinute;
    private final long routeDailyRequestLimit;
    private final Map<String, LocalCounter> local = new ConcurrentHashMap<>();

    public RedisGeoRequestLimiter(StringRedisTemplate redis,
            @Value("${geo.user-requests-per-minute:60}") long userRequestsPerMinute,
            @Value("${geo.daily-request-limit:5000}") long dailyRequestLimit,
            @Value("${routes.user-requests-per-minute:20}") long routeUserRequestsPerMinute,
            @Value("${routes.daily-request-limit:300}") long routeDailyRequestLimit) {
        this.redis = redis;
        this.userRequestsPerMinute = positive(userRequestsPerMinute, 60, "geo.user-requests-per-minute");
        this.dailyRequestLimit = positive(dailyRequestLimit, 5000, "geo.daily-request-limit");
        this.routeUserRequestsPerMinute = positive(routeUserRequestsPerMinute, 20, "routes.user-requests-per-minute");
        this.routeDailyRequestLimit = positive(routeDailyRequestLimit, 300, "routes.daily-request-limit");
    }

    @Override
    public void checkUser(String userId) {
        String caller = userId == null || userId.isBlank() ? "unknown" : userId;
        long minute = Instant.now().getEpochSecond() / 60;
        long count = increment("geo:rate:user:" + caller + ":" + minute, Duration.ofSeconds(120));
        if (count > userRequestsPerMinute) {
            log.warn("event=GEO_LIMIT_REACHED scope=user limit={}", userRequestsPerMinute);
            throw new GeoLimitReachedException("Trop de recherches d'adresse. Patientez une minute.");
        }
    }

    @Override
    public void checkDailyBudget() {
        long count = increment("geo:rate:day:" + DAY.format(Instant.now()), Duration.ofDays(2));
        if (count > dailyRequestLimit) {
            log.warn("event=GEO_LIMIT_REACHED scope=daily limit={}", dailyRequestLimit);
            throw new GeoLimitReachedException("La recherche d'adresse est momentanément indisponible.");
        }
    }

    /**
     * C6 R1. Compteurs separes de ceux de la recherche d'adresse : les deux
     * budgets doivent pouvoir s'epuiser independamment, sinon une journee de
     * recherches d'adresse fermerait les itineraires, et l'inverse.
     */
    @Override
    public void checkRouteUser(String userId) {
        String caller = userId == null || userId.isBlank() ? "unknown" : userId;
        long minute = Instant.now().getEpochSecond() / 60;
        long count = increment("geo:rate:route:user:" + caller + ":" + minute, Duration.ofSeconds(120));
        if (count > routeUserRequestsPerMinute) {
            log.warn("event=ROUTE_LIMIT_REACHED scope=user limit={}", routeUserRequestsPerMinute);
            throw new GeoLimitReachedException("Trop d’itinéraires demandés. Patientez une minute.");
        }
    }

    @Override
    public void checkRouteDailyBudget() {
        long count = increment("geo:rate:route:day:" + DAY.format(Instant.now()), Duration.ofDays(2));
        if (count > routeDailyRequestLimit) {
            log.warn("event=ROUTE_LIMIT_REACHED scope=daily limit={}", routeDailyRequestLimit);
            throw new GeoLimitReachedException("Les itinéraires sont momentanément indisponibles.");
        }
    }

    private long increment(String key, Duration ttl) {
        try {
            Long value = redis.opsForValue().increment(key);
            if (value != null) {
                if (value == 1L) redis.expire(key, ttl);
                return value;
            }
        } catch (RuntimeException e) {
            log.debug("Geo limiter counter unavailable, falling back in memory: {}", e.getMessage());
        }
        return localIncrement(key, ttl);
    }

    private long localIncrement(String key, Duration ttl) {
        Instant now = Instant.now();
        if (local.size() > MAX_LOCAL_KEYS) local.values().removeIf(counter -> counter.expiresAt().isBefore(now));
        LocalCounter counter = local.compute(key, (ignored, existing) ->
                existing == null || existing.expiresAt().isBefore(now)
                        ? new LocalCounter(new AtomicLong(), now.plus(ttl))
                        : existing);
        return counter.value().incrementAndGet();
    }

    private long positive(long value, long fallback, String name) {
        if (value > 0) return value;
        log.warn("event=GEO_LIMIT_CONFIG_INVALID property={} applied={}", name, fallback);
        return fallback;
    }

    private record LocalCounter(AtomicLong value, Instant expiresAt) {}
}
