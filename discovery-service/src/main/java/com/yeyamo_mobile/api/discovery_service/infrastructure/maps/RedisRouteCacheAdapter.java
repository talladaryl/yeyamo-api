package com.yeyamo_mobile.api.discovery_service.infrastructure.maps;

import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.discovery_service.application.maps.RouteResult;
import com.yeyamo_mobile.api.discovery_service.application.port.RouteCachePort;

/**
 * Les itineraires deja calcules, gardes dix minutes (C6 R1).
 *
 * <p>Redis etait deja en place dans ce service -- il porte le cache des adresses
 * resolues et les compteurs de budget -- donc le cache des itineraires y va
 * aussi : une entree posee par une instance sert a toutes les autres, ce qui est
 * exactement le but quand plusieurs personnes ouvrent le trajet vers la meme
 * sortie.</p>
 *
 * <p>Dix minutes, et pas davantage : au-dela, un trajet garde pourrait ne plus
 * correspondre a la route reelle. Et pas moins : l'aller-retour entre l'ecran de
 * la sortie et celui du trajet doit rester gratuit.</p>
 *
 * <p>Une panne du cache degrade vers un appel au fournisseur, jamais vers une
 * erreur : les deux methodes avalent leurs exceptions.</p>
 */
@Component
public class RedisRouteCacheAdapter implements RouteCachePort {
    private static final Logger log = LoggerFactory.getLogger(RedisRouteCacheAdapter.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final Duration ttl;

    public RedisRouteCacheAdapter(StringRedisTemplate redis, ObjectMapper mapper,
            @Value("${routes.cache-ttl-minutes:10}") long minutes) {
        this.redis = redis;
        this.mapper = mapper;
        this.ttl = Duration.ofMinutes(Math.max(1, minutes));
    }

    @Override
    public Optional<RouteResult> get(String key) {
        try {
            String value = redis.opsForValue().get(key);
            return value == null ? Optional.empty() : Optional.of(mapper.readValue(value, RouteResult.class));
        } catch (Exception unavailable) {
            // Le message peut porter la cle Redis, qui porte des coordonnees
            // arrondies : il reste en debug et n'est jamais remonte.
            log.debug("Route cache read unavailable: {}", unavailable.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @Override
    public void put(String key, RouteResult route) {
        if (route == null) return;
        try {
            redis.opsForValue().set(key, mapper.writeValueAsString(route), ttl);
        } catch (Exception unavailable) {
            log.debug("Route cache write unavailable: {}", unavailable.getClass().getSimpleName());
        }
    }
}
