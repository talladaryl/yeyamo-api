package com.yeyamo_mobile.api.discovery_service.infrastructure.geo;

import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.discovery_service.application.geo.PlaceDetails;
import com.yeyamo_mobile.api.discovery_service.application.port.GeoPlaceCachePort;

/**
 * Caches resolved addresses, so re-opening the same suggestion costs nothing.
 * A cache outage degrades to a provider call rather than to an error.
 */
@Component
public class RedisGeoPlaceCacheAdapter implements GeoPlaceCachePort {
    private static final Logger log = LoggerFactory.getLogger(RedisGeoPlaceCacheAdapter.class);
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final Duration ttl;

    public RedisGeoPlaceCacheAdapter(StringRedisTemplate redis, ObjectMapper mapper,
            @Value("${geo.place-cache-ttl-hours:24}") long hours) {
        this.redis = redis;
        this.mapper = mapper;
        this.ttl = Duration.ofHours(Math.max(1, hours));
    }

    @Override
    public Optional<PlaceDetails> get(String placeId, String languageCode) {
        try {
            String value = redis.opsForValue().get(key(placeId, languageCode));
            return value == null ? Optional.empty() : Optional.of(mapper.readValue(value, PlaceDetails.class));
        } catch (Exception e) {
            log.debug("Geo place cache read unavailable: {}", e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void put(PlaceDetails details, String languageCode) {
        if (details == null || details.placeId() == null || details.placeId().isBlank()) return;
        try {
            redis.opsForValue().set(key(details.placeId(), languageCode), mapper.writeValueAsString(details), ttl);
        } catch (Exception e) {
            log.debug("Geo place cache write unavailable: {}", e.getMessage());
        }
    }

    private String key(String placeId, String languageCode) {
        return "geo:place:" + languageCode + ":" + placeId;
    }
}
