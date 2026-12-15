package com.yeyamo_mobile.api.discovery_service.infrastructure.geo;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import tools.jackson.databind.JsonNode;

import com.yeyamo_mobile.api.discovery_service.application.geo.AutocompleteQuery;
import com.yeyamo_mobile.api.discovery_service.application.geo.PlaceDetails;
import com.yeyamo_mobile.api.discovery_service.application.geo.PlaceSuggestion;
import com.yeyamo_mobile.api.discovery_service.application.port.GeoPlacesPort;
import com.yeyamo_mobile.api.discovery_service.infrastructure.maps.ExternalMapsException;
import com.yeyamo_mobile.api.discovery_service.infrastructure.maps.GoogleApiClient;
import com.yeyamo_mobile.api.discovery_service.infrastructure.maps.GoogleMapsProperties;

/**
 * Places API (New) : Autocomplete, puis Place Details sur la suggestion choisie.
 *
 * <p>La cle voyage dans l'en-tete {@code X-Goog-Api-Key} et ne figure dans
 * aucune reponse. Les masques de champs restent au minimum utile, parce que
 * Google facture par groupe de champs.</p>
 *
 * <p>C7 E3/E4. Le client HTTP, ses delais et la traduction des erreurs sont
 * ceux de {@link GoogleApiClient}, partages avec les autres adaptateurs Google.
 * Le corps est lu avec le {@code JsonNode} de Jackson 3, celui du convertisseur
 * reellement installe par Spring Boot 4.</p>
 */
@Component
public class GooglePlacesAdapter implements GeoPlacesPort {
    static final String AUTOCOMPLETE_FIELDS = "suggestions.placePrediction.placeId,"
            + "suggestions.placePrediction.text.text,"
            + "suggestions.placePrediction.structuredFormat.mainText.text,"
            + "suggestions.placePrediction.structuredFormat.secondaryText.text";
    static final String DETAILS_FIELDS = "id,formattedAddress,displayName,location";
    /** Google rejette un rayon de biais au-dela de cette valeur. */
    static final double MAX_BIAS_RADIUS_METERS = 50000d;

    private final GoogleApiClient http;
    private final String baseUrl;
    private final String apiKey;
    private final double biasRadiusMeters;

    public GooglePlacesAdapter(GoogleApiClient http, GoogleMapsProperties maps,
            @Value("${google.places.base-url:https://places.googleapis.com}") String baseUrl,
            @Value("${geo.bias-radius-meters:30000}") double biasRadiusMeters) {
        this.http = http;
        this.apiKey = maps.apiKey();
        this.baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://places.googleapis.com" : baseUrl;
        this.biasRadiusMeters = Math.min(MAX_BIAS_RADIUS_METERS, Math.max(1d, biasRadiusMeters));
    }

    @Override
    public List<PlaceSuggestion> autocomplete(AutocompleteQuery query) {
        JsonNode root = http.post(URI.create(baseUrl + "/v1/places:autocomplete"),
                Map.of("X-Goog-Api-Key", apiKey, "X-Goog-FieldMask", AUTOCOMPLETE_FIELDS),
                autocompleteBody(query, biasRadiusMeters));
        // Aucune suggestion n'est une reponse normale, pas une erreur : la liste
        // vide remonte telle quelle et l'ecran affiche « Aucune adresse trouvee ».
        return mapSuggestions(root);
    }

    @Override
    public PlaceDetails details(String placeId, String languageCode, String sessionToken) {
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(baseUrl)
                .path("/v1/places/{placeId}")
                .queryParam("languageCode", languageCode);
        if (sessionToken != null) uri.queryParam("sessionToken", sessionToken);
        JsonNode root = http.get(uri.build(placeId),
                Map.of("X-Goog-Api-Key", apiKey, "X-Goog-FieldMask", DETAILS_FIELDS));
        return mapDetails(root, placeId);
    }

    /** Le corps d'une requete Autocomplete (New). Seul {@code input} est exige par Google. */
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
            if (placeId.isBlank()) continue; // une prediction de requete ne porte aucun lieu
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
        if (location == null || !location.hasNonNull("latitude") || !location.hasNonNull("longitude")) {
            throw new ExternalMapsException("ADDRESS_NOT_FOUND", "Adresse introuvable", HttpStatus.NOT_FOUND);
        }
        String address = text(root.path("formattedAddress"));
        String name = text(root.path("displayName").path("text"));
        String id = text(root.path("id"));
        return new PlaceDetails(id.isBlank() ? placeId : id, address.isBlank() ? name : address,
                name.isBlank() ? address : name, location.path("latitude").asDouble(),
                location.path("longitude").asDouble());
    }

    private static String text(JsonNode node) {
        return node == null || node.isMissingNode() || node.isNull() ? "" : node.asString("");
    }
}
