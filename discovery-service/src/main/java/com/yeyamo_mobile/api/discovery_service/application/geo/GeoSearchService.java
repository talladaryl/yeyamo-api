package com.yeyamo_mobile.api.discovery_service.application.geo;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.yeyamo_mobile.api.discovery_service.application.maps.Coordinate;
import com.yeyamo_mobile.api.discovery_service.application.maps.GeocodeResult;
import com.yeyamo_mobile.api.discovery_service.application.maps.MapsService;
import com.yeyamo_mobile.api.discovery_service.application.port.GeoPlaceCachePort;
import com.yeyamo_mobile.api.discovery_service.application.port.GeoPlacesPort;
import com.yeyamo_mobile.api.discovery_service.application.port.GeoRequestLimiterPort;

/**
 * Address search, served from the server so the provider key is never exposed.
 *
 * <p>Logging discipline: no personal data. Neither the query text nor the caller position is logged,
 * only the query length, the country used for the search and the number of results.
 */
@Service
public class GeoSearchService {
    private static final Logger log = LoggerFactory.getLogger(GeoSearchService.class);
    /** Below three characters a provider call is wasted money. */
    static final int MIN_INPUT_LENGTH = 3;
    static final int MAX_INPUT_LENGTH = 200;
    /** Google place ids are URL-safe tokens; this keeps them out of the request path logic. */
    private static final Pattern PLACE_ID = Pattern.compile("[A-Za-z0-9_-]{4,512}");
    private static final Pattern COUNTRY_CODE = Pattern.compile("[A-Za-z]{2}");

    private final GeoPlacesPort places;
    private final GeoPlaceCachePort cache;
    private final GeoRequestLimiterPort limiter;
    private final MapsService maps;
    private final String defaultCountry;
    private final String language;

    public GeoSearchService(GeoPlacesPort places, GeoPlaceCachePort cache, GeoRequestLimiterPort limiter,
            MapsService maps,
            @Value("${geo.default-country:CM}") String defaultCountry,
            @Value("${geo.language:fr}") String language) {
        this.places = places;
        this.cache = cache;
        this.limiter = limiter;
        this.maps = maps;
        this.defaultCountry = normalizeCountry(defaultCountry, "CM");
        this.language = language == null || language.isBlank() ? "fr" : language.trim();
    }

    /**
     * @param userId     the caller, used for the per-minute allowance only.
     * @param profileCountry the country of the caller profile; falls back to the configured default.
     * @param bias       the caller position when known, otherwise null.
     */
    public List<PlaceSuggestion> autocomplete(String userId, String input, String sessionToken, String profileCountry,
            Coordinate bias) {
        String text = input == null ? "" : input.trim();
        if (text.length() < MIN_INPUT_LENGTH)
            throw new IllegalArgumentException("La recherche doit contenir au moins " + MIN_INPUT_LENGTH + " caractères");
        if (text.length() > MAX_INPUT_LENGTH)
            throw new IllegalArgumentException("La recherche est trop longue");
        if (sessionToken == null || sessionToken.isBlank())
            throw new IllegalArgumentException("Un jeton de session est requis");
        String country = normalizeCountry(profileCountry, defaultCountry);
        limiter.checkUser(userId);
        limiter.checkDailyBudget();
        List<PlaceSuggestion> suggestions = places
                .autocomplete(new AutocompleteQuery(text, sessionToken.trim(), country, language, bias));
        log.info("event=GEO_AUTOCOMPLETE input_length={} country={} biased={} results={}", text.length(), country,
                bias != null, suggestions.size());
        return suggestions;
    }

    /** Resolves one suggestion. Served from the cache when the same address was resolved recently. */
    public PlaceDetails place(String userId, String placeId, String sessionToken) {
        String id = placeId == null ? "" : placeId.trim();
        if (!PLACE_ID.matcher(id).matches()) throw new IllegalArgumentException("Identifiant de lieu invalide");
        limiter.checkUser(userId);
        Optional<PlaceDetails> cached = cache.get(id, language);
        if (cached.isPresent()) {
            log.info("event=GEO_PLACE_DETAILS cached=true");
            return cached.get();
        }
        limiter.checkDailyBudget();
        PlaceDetails details = places.details(id, language, sessionToken == null || sessionToken.isBlank() ? null
                : sessionToken.trim());
        cache.put(details, language);
        log.info("event=GEO_PLACE_DETAILS cached=false");
        return details;
    }

    /**
     * Turns a position into an address. Delegates to the geocoding adapter already in place, so the
     * mobile application has a single response shape for a chosen address.
     */
    public PlaceDetails reverse(String userId, double latitude, double longitude) {
        limiter.checkUser(userId);
        limiter.checkDailyBudget();
        GeocodeResult result = maps.reverse(latitude, longitude);
        log.info("event=GEO_REVERSE resolved={}", result != null);
        return new PlaceDetails(result.placeId(), result.formattedAddress(), label(result), result.latitude(),
                result.longitude());
    }

    private String label(GeocodeResult result) {
        if (result.components() != null) {
            for (String key : List.of("locality", "administrative_area_level_2", "administrative_area_level_1")) {
                String value = result.components().get(key);
                if (value != null && !value.isBlank()) return value;
            }
        }
        return result.formattedAddress();
    }

    private String normalizeCountry(String candidate, String fallback) {
        if (candidate == null || !COUNTRY_CODE.matcher(candidate.trim()).matches()) return fallback;
        return candidate.trim().toUpperCase(Locale.ROOT);
    }
}
