package com.yeyamo_mobile.api.interaction_service.infrastructure.cache;

import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.interaction_service.application.port.LikesReceivedCachePort;

/**
 * Le total des « j'aime » recus, garde dans Redis (P4).
 *
 * <p>Meme delai que les compteurs de publication ({@code interaction.cache.ttl-seconds}),
 * et meme regle : une panne de Redis n'est JAMAIS une erreur pour l'appelant --
 * elle se traduit par un cache vide, donc par un recalcul. Un profil ne doit pas
 * tomber parce qu'un cache est indisponible.</p>
 */
@Component
public class RedisLikesReceivedCacheAdapter implements LikesReceivedCachePort {

    private static final Logger log = LoggerFactory.getLogger(RedisLikesReceivedCacheAdapter.class);

    private final StringRedisTemplate redis;
    private final Duration ttl;

    public RedisLikesReceivedCacheAdapter(StringRedisTemplate redis,
            @Value("${interaction.cache.ttl-seconds:60}") long seconds) {
        this.redis = redis;
        this.ttl = Duration.ofSeconds(seconds);
    }

    @Override
    public Optional<Long> get(String authorId) {
        try {
            String value = redis.opsForValue().get(key(authorId));
            return value == null ? Optional.empty() : Optional.of(Long.parseLong(value));
        } catch (RuntimeException failure) {
            log.debug("Redis read unavailable: {}", failure.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void put(String authorId, long total) {
        try {
            redis.opsForValue().set(key(authorId), Long.toString(total), ttl);
        } catch (RuntimeException failure) {
            log.debug("Redis write unavailable: {}", failure.getMessage());
        }
    }

    @Override
    public void evict(String authorId) {
        try {
            redis.delete(key(authorId));
        } catch (RuntimeException failure) {
            log.debug("Redis eviction unavailable: {}", failure.getMessage());
        }
    }

    /** L'identifiant du compte n'est pas une donnee personnelle, mais il ne sort pas d'ici. */
    private String key(String authorId) {
        return "interaction:user:" + authorId + ":likes-received";
    }
}
