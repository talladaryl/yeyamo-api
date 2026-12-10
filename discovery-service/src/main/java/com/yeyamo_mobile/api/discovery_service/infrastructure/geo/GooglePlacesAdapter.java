package com.yeyamo_mobile.api.discovery_service.infrastructure.geo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.yeyamo_mobile.api.discovery_service.application.geo.AutocompleteQuery;
import com.yeyamo_mobile.api.discovery_service.application.geo.PlaceDetails;
import com.yeyamo_mobile.api.discovery_service.application.geo.PlaceSuggestion;
import com.yeyamo_mobile.api.discovery_service.application.port.GeoPlacesPort;
import com.yeyamo_mobile.api.discovery_service.infrastructure.maps.ExternalMapsException;
import com.yeyamo_mobile.api.discovery_service.infrastructure.maps.GoogleMapsProperties;

/**
 * Places API (New) client: Autocomplete, then Place Details on the chosen suggestion.
 *
 * <p>The api key travels in the X-Goog-Api-Key header and is never part of a response. Field masks
 * are kept to the minimum the mobile application needs, because Google bills per field group.
 * The request/response mapping is exposed to the tests, so the provider field names are pinned.
 */
@Component
public class GooglePlacesAdapter implements GeoPlacesPort {
    static final String AUTOCOMPLETE_FIELDS = "suggestions.placePrediction.placeId,"
            + "suggestions.placePrediction.text.text,"
            + "suggestions.placePrediction.structuredFormat.mainText.text,"
            + "suggestions.placePrediction.structuredFormat.secondaryText.text";
    static final String DETAILS_FIELDS = "id,formattedAddress,displayName,location";
    /** Google rejects a bias radius above this value. */
    static final double MAX_BIAS_RADIUS_METERS = 50000d;

    private final RestClient places;
    private final String apiKey;
    private final double biasRadiusMeters;

    public GooglePlacesAdapter(GoogleMapsProperties maps,
            @Value("${google.places.base-url:https://places.googleapis.com}") String baseUrl,
            @Value("${geo.bias-radius-meters:30000}") double biasRadiusMeters) {
        this.apiKey = maps.apiKey();
        this.biasRadiusMeters = Math.min(MAX_BIAS_RADIUS_METERS, Math.max(1d, biasRadiusMeters));
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(10000);
        this.places = RestClient.builder()
                .baseUrl(baseUrl == null || baseUrl.isBlank() ? "https://places.googleapis.com" : baseUrl)
                .requestFactory(factory).build();
    }

    @Override
    public List<PlaceSuggestion> autocomplete(AutocompleteQuery query) {
        Map<String, Object> body = autocompleteBody(query, biasRadiusMeters);
        JsonNode root = execute(() -> places.post().uri("/v1/places:autocomplete")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Goog-Api-Key", apiKey)
                .header("X-Goog-FieldMask", AUTOCOMPLETE_FIELDS)
                .body(body).retrieve().body(JsonNode.class));
        return mapSuggestions(root);
    }

    @Override
    public PlaceDetails details(String placeId, String languageCode, String sessionToken) {
        JsonNode root = execute(() -> places.get().uri(uri -> {
            uri.path("/v1/places/{placeId}").queryParam("languageCode", languageCode);
            if (sessionToken != null) uri.queryParam("sessionToken", sessionToken);
            return uri.build(placeId);
        }).header("X-Goog-Api-Key", apiKey).header("X-Goog-FieldMask", DETAILS_FIELDS)
                .retrieve().body(JsonNode.class));
        return mapDetails(root, placeId);
    }

    /** The Autocomplete (New) request body. Only {@code input} is required by Google. */
    static Map<String, Object> autocompleteBody(AutocompleteQuery query, double radiusMeters) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("input", query.input());
        body.put("languageCode", query.languageCode());
        body.put("sessionToken", query.sessionToken());
        if (query.countryCode() != null)
            body.put("includedRegionCodes", List.of(query.countryCode().toLowerCase(Locale.ROOT)));
        if (query.bias() != null)
            body.put("locationBias", Map.of("circle", Map.of(
                    "center", Map.of("latitude", query.bias().latitude(), "longitude", query.bias().longitude()),
                    "radius", Math.min(MAX_BIAS_RADIUS_METERS, Math.max(1d, radiusMeters)))));
        return body;
    }

    static List<PlaceSuggestion> mapSuggestions(JsonNode root) {
        List<PlaceSuggestion> suggestions = new ArrayList<>();
        if (root != null) for (JsonNode suggestion : root.path("suggestions")) {
            JsonNode prediction = suggestion.path("placePrediction");
            String placeId = text(prediction.path("placeId"));
            if (placeId.isBlank()) continue; // query predictions carry no place to resolve
            JsonNode structured = prediction.path("structuredFormat");
            String description = text(prediction.path("text").path("text"));
            String main = text(structured.path("mainText").path("text"));
            suggestions.add(new PlaceSuggestion(placeId, description.isBlank() ? main : description,
                    main.isBlank() ? description : main, text(structured.path("secondaryText").path("text"))));
        }
        return List.copyOf(suggestions);
    }

    static PlaceDetails mapDetails(JsonNode root, String placeId) {
        JsonNode location = root == null ? null : root.path("location");
        if (location == null || !location.hasNonNull("latitude") || !location.hasNonNull("longitude"))
            throw new ExternalMapsException("LOCATION_NOT_FOUND", "Adresse introuvable", HttpStatus.NOT_FOUND);
        String address = text(root.path("formattedAddress"));
        String name = text(root.path("displayName").path("text"));
        String id = text(root.path("id"));
        return new PlaceDetails(id.isBlank() ? placeId : id, address.isBlank() ? name : address,
                name.isBlank() ? address : name, location.path("latitude").asDouble(),
                location.path("longitude").asDouble());
    }

    private static String text(JsonNode node) {
        return node == null || node.isMissingNode() || node.isNull() ? "" : node.asText("");
    }

    private <T> T execute(Supplier<T> call) {
        for (int attempt = 1;; attempt++) {
            try { return call.get(); }
            catch (HttpClientErrorException e) {
                if (e.getStatusCode().value() == 429 && attempt < 3) continue;
                throw httpError(e.getStatusCode());
            }
            catch (HttpServerErrorException e) {
                if (attempt < 3) continue;
                throw httpError(e.getStatusCode());
            }
            catch (ResourceAccessException e) {
                throw new ExternalMapsException("MAPS_PROVIDER_UNAVAILABLE",
                        "Service cartographique temporairement indisponible", HttpStatus.SERVICE_UNAVAILABLE);
            }
        }
    }

    private ExternalMapsException httpError(HttpStatusCode status) {
        if (status.value() == 403)
            return new ExternalMapsException("MAPS_PROVIDER_FORBIDDEN", "Service cartographique non autorisé",
                    HttpStatus.FORBIDDEN);
        if (status.value() == 429)
            return new ExternalMapsException("MAPS_RATE_LIMITED", "Service cartographique temporairement limité",
                    HttpStatus.TOO_MANY_REQUESTS);
        if (status.value() == 404)
            return new ExternalMapsException("LOCATION_NOT_FOUND", "Adresse introuvable", HttpStatus.NOT_FOUND);
        if (status.is4xxClientError())
            return new ExternalMapsException("INVALID_REQUEST", "Requête cartographique invalide",
                    HttpStatus.BAD_REQUEST);
        return new ExternalMapsException("MAPS_PROVIDER_UNAVAILABLE",
                "Service cartographique temporairement indisponible", HttpStatus.SERVICE_UNAVAILABLE);
    }
}
