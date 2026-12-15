package com.yeyamo_mobile.api.discovery_service.infrastructure.geo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.discovery_service.application.geo.AutocompleteQuery;
import com.yeyamo_mobile.api.discovery_service.application.geo.PlaceDetails;
import com.yeyamo_mobile.api.discovery_service.application.geo.PlaceSuggestion;
import com.yeyamo_mobile.api.discovery_service.application.maps.Coordinate;
import com.yeyamo_mobile.api.discovery_service.infrastructure.maps.ExternalMapsException;

/**
 * Pins the Places API (New) field names. C7 E4 : le JsonNode est celui de
 * Jackson 3 (tools.jackson), la seule version que le convertisseur HTTP de
 * Spring Boot 4 sait construire -- lire vers celui de Jackson 2 sortait en 500.
 *
 * Pins the Places API (New) field names. These payloads are the shapes documented by Google; if the
 * mapping drifts, the mobile application silently loses the suggestion list or the position.
 */
class GooglePlacesAdapterMappingTests {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void readsSuggestionsFromTheDocumentedAutocompleteShape() throws Exception {
        JsonNode root = mapper.readTree("""
                {"suggestions":[
                  {"placePrediction":{"place":"places/ChIJ1","placeId":"ChIJ1",
                    "text":{"text":"Bastos, Yaoundé, Cameroun"},
                    "structuredFormat":{"mainText":{"text":"Bastos"},"secondaryText":{"text":"Yaoundé, Cameroun"}}}},
                  {"queryPrediction":{"text":{"text":"bastos restaurants"}}},
                  {"placePrediction":{"placeId":"ChIJ2","text":{"text":"Bastos Market"},
                    "structuredFormat":{"mainText":{"text":"Bastos Market"}}}}
                ]}""");
        List<PlaceSuggestion> suggestions = GooglePlacesAdapter.mapSuggestions(root);
        assertEquals(2, suggestions.size(), "a query prediction carries no place to resolve");
        assertEquals("ChIJ1", suggestions.get(0).placeId());
        assertEquals("Bastos, Yaoundé, Cameroun", suggestions.get(0).description());
        assertEquals("Bastos", suggestions.get(0).mainText());
        assertEquals("Yaoundé, Cameroun", suggestions.get(0).secondaryText());
        assertEquals("", suggestions.get(1).secondaryText(), "a missing secondary text is empty, never null");
    }

    @Test
    void toleratesAnEmptyAnswer() throws Exception {
        assertEquals(List.of(), GooglePlacesAdapter.mapSuggestions(mapper.readTree("{}")));
        assertEquals(List.of(), GooglePlacesAdapter.mapSuggestions(null));
    }

    @Test
    void readsPlaceDetailsFromTheDocumentedShape() throws Exception {
        JsonNode root = mapper.readTree("""
                {"id":"ChIJ1","formattedAddress":"Rue 1.234, Yaoundé, Cameroun",
                 "displayName":{"text":"Bastos","languageCode":"fr"},
                 "location":{"latitude":3.8905,"longitude":11.5213}}""");
        PlaceDetails details = GooglePlacesAdapter.mapDetails(root, "fallback");
        assertEquals("ChIJ1", details.placeId());
        assertEquals("Rue 1.234, Yaoundé, Cameroun", details.formattedAddress());
        assertEquals("Bastos", details.displayName());
        assertEquals(3.8905, details.latitude());
        assertEquals(11.5213, details.longitude());
    }

    @Test
    void refusesDetailsWithoutAPosition() throws Exception {
        var error = assertThrows(ExternalMapsException.class,
                () -> GooglePlacesAdapter.mapDetails(mapper.readTree("{\"id\":\"ChIJ1\"}"), "ChIJ1"));
        // C7 3.4. Le code unifie des absences d'adresse est ADDRESS_NOT_FOUND,
        // rendu en 404 ; les pannes du fournisseur passent par MAPS_UNAVAILABLE.
        assertEquals("ADDRESS_NOT_FOUND", error.code());
        assertThrows(ExternalMapsException.class, () -> GooglePlacesAdapter.mapDetails(null, "ChIJ1"));
    }

    @Test
    void buildsTheAutocompleteBodyWithTheDocumentedFieldNames() {
        Map<String, Object> body = GooglePlacesAdapter.autocompleteBody(
                new AutocompleteQuery("Bastos", "session-1", "CM", "fr", new Coordinate(3.87, 11.52)), 30000d);
        assertEquals("Bastos", body.get("input"));
        assertEquals("fr", body.get("languageCode"));
        assertEquals("session-1", body.get("sessionToken"));
        assertEquals(List.of("cm"), body.get("includedRegionCodes"));
        @SuppressWarnings("unchecked")
        Map<String, Object> circle = (Map<String, Object>) ((Map<String, Object>) body.get("locationBias"))
                .get("circle");
        assertEquals(30000d, circle.get("radius"));
        @SuppressWarnings("unchecked")
        Map<String, Object> center = (Map<String, Object>) circle.get("center");
        assertEquals(3.87, center.get("latitude"));
        assertEquals(11.52, center.get("longitude"));
    }

    @Test
    void omitsTheBiasWhenThePositionIsUnknownAndClampsTheRadius() {
        Map<String, Object> body = GooglePlacesAdapter.autocompleteBody(
                new AutocompleteQuery("Bastos", "session-1", "CM", "fr", null), 30000d);
        assertFalse(body.containsKey("locationBias"));
        Map<String, Object> wide = GooglePlacesAdapter.autocompleteBody(
                new AutocompleteQuery("Bastos", "s", "CM", "fr", new Coordinate(3.87, 11.52)), 999999d);
        @SuppressWarnings("unchecked")
        Map<String, Object> circle = (Map<String, Object>) ((Map<String, Object>) wide.get("locationBias"))
                .get("circle");
        assertEquals(GooglePlacesAdapter.MAX_BIAS_RADIUS_METERS, circle.get("radius"));
    }

    @Test
    void keepsTheFieldMasksMinimalAndWithoutSpaces() {
        assertFalse(GooglePlacesAdapter.AUTOCOMPLETE_FIELDS.contains(" "));
        assertFalse(GooglePlacesAdapter.DETAILS_FIELDS.contains(" "));
        assertTrue(GooglePlacesAdapter.DETAILS_FIELDS.contains("location"));
        assertFalse(GooglePlacesAdapter.DETAILS_FIELDS.contains("*"), "a wildcard mask bills every field group");
    }
}
