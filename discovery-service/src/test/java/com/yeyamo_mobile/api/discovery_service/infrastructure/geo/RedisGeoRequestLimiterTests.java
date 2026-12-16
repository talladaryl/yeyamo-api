package com.yeyamo_mobile.api.discovery_service.infrastructure.geo;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.yeyamo_mobile.api.discovery_service.application.geo.GeoLimitReachedException;

/**
 * The counters normally live in Redis. Here Redis is unusable, which exercises the in-process
 * fallback: a counter outage must not open the provider bill.
 */
class RedisGeoRequestLimiterTests {
    private final StringRedisTemplate unusableRedis = mock(StringRedisTemplate.class);

    @Test
    void refusesACallerBeyondItsPerMinuteAllowance() {
        var limiter = new RedisGeoRequestLimiter(unusableRedis, 3, 1000, 20, 300);
        for (int i = 0; i < 3; i++) assertDoesNotThrow(() -> limiter.checkUser("user-1"));
        assertThrows(GeoLimitReachedException.class, () -> limiter.checkUser("user-1"));
        assertDoesNotThrow(() -> limiter.checkUser("user-2"), "the allowance is per caller");
    }

    @Test
    void refusesEveryoneBeyondTheGlobalDailyBudget() {
        var limiter = new RedisGeoRequestLimiter(unusableRedis, 1000, 2, 20, 300);
        assertDoesNotThrow(limiter::checkDailyBudget);
        assertDoesNotThrow(limiter::checkDailyBudget);
        assertThrows(GeoLimitReachedException.class, limiter::checkDailyBudget);
    }

    @Test
    void anAbsentCallerIsStillCounted() {
        var limiter = new RedisGeoRequestLimiter(unusableRedis, 1, 1000, 20, 300);
        assertDoesNotThrow(() -> limiter.checkUser(null));
        assertThrows(GeoLimitReachedException.class, () -> limiter.checkUser(null));
    }

    // ---- C6 R1 : le budget des itineraires -------------------------------

    @Test
    void refusesACallerBeyondItsPerMinuteRouteAllowance() {
        var limiter = new RedisGeoRequestLimiter(unusableRedis, 1000, 1000, 2, 300);
        for (int i = 0; i < 2; i++) assertDoesNotThrow(() -> limiter.checkRouteUser("user-1"));
        assertThrows(GeoLimitReachedException.class, () -> limiter.checkRouteUser("user-1"));
        assertDoesNotThrow(() -> limiter.checkRouteUser("user-2"), "l'allocation est par appelant");
    }

    @Test
    void refusesEveryoneBeyondTheDailyRouteBudget() {
        var limiter = new RedisGeoRequestLimiter(unusableRedis, 1000, 1000, 1000, 2);
        assertDoesNotThrow(limiter::checkRouteDailyBudget);
        assertDoesNotThrow(limiter::checkRouteDailyBudget);
        assertThrows(GeoLimitReachedException.class, limiter::checkRouteDailyBudget);
    }

    @Test
    void theTwoBudgetsAreIndependent() {
        // Une journee chargee en recherches d'adresse ne doit pas fermer les
        // itineraires, et reciproquement : les compteurs ont des cles distinctes.
        var limiter = new RedisGeoRequestLimiter(unusableRedis, 1, 1, 5, 5);
        assertDoesNotThrow(() -> limiter.checkUser("user-1"));
        assertDoesNotThrow(limiter::checkDailyBudget);
        assertThrows(GeoLimitReachedException.class, limiter::checkDailyBudget);

        assertDoesNotThrow(() -> limiter.checkRouteUser("user-1"), "le budget d'itinéraire est intact");
        assertDoesNotThrow(limiter::checkRouteDailyBudget);
    }

    @Test
    void anInvalidRouteLimitFallsBackToTwentyAndThreeHundred() {
        var limiter = new RedisGeoRequestLimiter(unusableRedis, 1000, 1000, 0, -1);
        for (int i = 0; i < 20; i++) assertDoesNotThrow(() -> limiter.checkRouteUser("user-4"));
        assertThrows(GeoLimitReachedException.class, () -> limiter.checkRouteUser("user-4"));
        for (int i = 0; i < 300; i++) assertDoesNotThrow(limiter::checkRouteDailyBudget);
        assertThrows(GeoLimitReachedException.class, limiter::checkRouteDailyBudget);
    }

    @Test
    void anInvalidLimitFallsBackToTheDefaultInsteadOfBlockingOrOpening() {
        var limiter = new RedisGeoRequestLimiter(unusableRedis, 0, 0, 0, 0);
        for (int i = 0; i < 60; i++) assertDoesNotThrow(() -> limiter.checkUser("user-3"));
        assertThrows(GeoLimitReachedException.class, () -> limiter.checkUser("user-3"));
    }
}
