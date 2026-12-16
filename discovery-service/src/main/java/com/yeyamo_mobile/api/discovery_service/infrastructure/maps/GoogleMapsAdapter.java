package com.yeyamo_mobile.api.discovery_service.infrastructure.maps;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import tools.jackson.databind.JsonNode;

import com.yeyamo_mobile.api.discovery_service.application.maps.Coordinate;
import com.yeyamo_mobile.api.discovery_service.application.maps.GeocodeResult;
import com.yeyamo_mobile.api.discovery_service.application.maps.RouteResult;
import com.yeyamo_mobile.api.discovery_service.application.maps.TravelMode;
import com.yeyamo_mobile.api.discovery_service.application.port.ExternalMapsPort;

/**
 * Geocodage, geocodage inverse et itineraire, par les API de Google.
 *
 * <p>C7 E4. Le corps des reponses etait lu vers le {@code JsonNode} de
 * Jackson 2 alors que Spring Boot 4 installe le convertisseur de Jackson 3 :
 * {@code GET /api/v1/geo/reverse} sortait en 500 sur une reponse pourtant
 * valide. Tout passe desormais par {@link GoogleApiClient}, qui tient le seul
 * client HTTP du service, ses delais et la traduction des erreurs.</p>
 */
@Component
public class GoogleMapsAdapter implements ExternalMapsPort {
    private final GoogleApiClient http;
    private final GoogleMapsProperties properties;

    public GoogleMapsAdapter(GoogleApiClient http, GoogleMapsProperties properties) {
        this.http = http;
        this.properties = properties;
    }

    @Override
    public GeocodeResult geocode(String address) {
        return mapGeocode(http.get(geocodingUri(builder -> builder.queryParam("address", address)), Map.of()));
    }

    @Override
    public GeocodeResult reverseGeocode(Coordinate coordinate) {
        return mapGeocode(http.get(geocodingUri(builder -> builder.queryParam("latlng",
                coordinate.latitude() + "," + coordinate.longitude())), Map.of()));
    }

    @Override
    public RouteResult route(Coordinate origin, Coordinate destination, TravelMode mode) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("origin", waypoint(origin));
        body.put("destination", waypoint(destination));
        body.put("travelMode", mode.name());
        body.put("polylineQuality", "OVERVIEW");
        // C6 R1. Sans conscience du trafic, explicitement : c'est deja le defaut
        // de l'API, mais l'ecrire garantit que le tarif reste celui de
        // « Routes Essentials ». Le champ n'est valide que pour un trajet
        // motorise -- pose sur WALK, l'API repond INVALID_ARGUMENT.
        if (mode == TravelMode.DRIVE) body.put("routingPreference", "TRAFFIC_UNAWARE");
        URI uri = URI.create(properties.routesBaseUrl() + "/directions/v2:computeRoutes");
        JsonNode root = http.post(uri, Map.of(
                "X-Goog-Api-Key", properties.apiKey(),
                "X-Goog-FieldMask", "routes.distanceMeters,routes.duration,routes.polyline.encodedPolyline"), body);
        ExternalMapsException refusal = http.refusalOf(root == null ? null : root.path("error").path("status").asString(null));
        if (refusal != null) throw refusal;
        JsonNode route = root == null ? null : root.path("routes").path(0);
        if (route == null || route.isMissingNode()) {
            throw new ExternalMapsException("ADDRESS_NOT_FOUND", "Aucun itinéraire disponible", HttpStatus.NOT_FOUND);
        }
        return new RouteResult(route.path("distanceMeters").asLong(),
                durationSeconds(route.path("duration").asString("")),
                route.path("polyline").path("encodedPolyline").asString(""), origin, destination);
    }

    private URI geocodingUri(java.util.function.UnaryOperator<UriComponentsBuilder> parameters) {
        return parameters.apply(UriComponentsBuilder.fromUriString(properties.baseUrl())
                .path("/maps/api/geocode/json"))
                .queryParam("key", properties.apiKey())
                .build().toUri();
    }

    private Map<String, Object> waypoint(Coordinate point) {
        return Map.of("location", Map.of("latLng",
                Map.of("latitude", point.latitude(), "longitude", point.longitude())));
    }

    private GeocodeResult mapGeocode(JsonNode root) {
        ExternalMapsException refusal = http.refusalOf(root == null ? null : root.path("status").asString(null));
        if (refusal != null) throw refusal;
        JsonNode first = root == null ? null : root.path("results").path(0);
        if (first == null || first.isMissingNode()) {
            throw new ExternalMapsException("ADDRESS_NOT_FOUND", "Adresse introuvable", HttpStatus.NOT_FOUND);
        }
        JsonNode location = first.path("geometry").path("location");
        Map<String, String> components = new LinkedHashMap<>();
        for (JsonNode component : first.path("address_components")) {
            String value = component.path("long_name").asString("");
            for (JsonNode type : component.path("types")) components.putIfAbsent(type.asString(""), value);
        }
        return new GeocodeResult(first.path("formatted_address").asString(""),
                location.path("lat").asDouble(), location.path("lng").asDouble(),
                first.path("place_id").asString(""), components);
    }

    private long durationSeconds(String duration) {
        try {
            return Math.round(Double.parseDouble(duration.replace("s", "")));
        } catch (RuntimeException unreadable) {
            return 0;
        }
    }
}
