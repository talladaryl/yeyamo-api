package com.yeyamo_mobile.api.discovery_service.infrastructure.web;

import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.discovery_service.application.geo.GeoSearchService;
import com.yeyamo_mobile.api.discovery_service.application.geo.PlaceDetails;
import com.yeyamo_mobile.api.discovery_service.application.geo.PlaceSuggestion;
import com.yeyamo_mobile.api.discovery_service.application.maps.Coordinate;

/**
 * Address search for the mobile application. The provider key stays on the server; the client only
 * ever sees suggestions and resolved addresses.
 */
@RestController
@RequestMapping("/api/v1/geo")
public class GeoController {
    private final GeoSearchService geo;

    public GeoController(GeoSearchService geo) { this.geo = geo; }

    @GetMapping("/autocomplete")
    public List<PlaceSuggestion> autocomplete(@RequestParam String input, @RequestParam String sessionToken,
            @RequestParam(required = false) Double latitude, @RequestParam(required = false) Double longitude,
            Authentication authentication) {
        return geo.autocomplete(userId(authentication), input, sessionToken, country(authentication),
                bias(latitude, longitude));
    }

    @GetMapping("/place/{placeId}")
    public PlaceDetails place(@PathVariable String placeId,
            @RequestParam(required = false) String sessionToken, Authentication authentication) {
        return geo.place(userId(authentication), placeId, sessionToken);
    }

    @GetMapping("/reverse")
    public PlaceDetails reverse(@RequestParam double latitude, @RequestParam double longitude,
            Authentication authentication) {
        return geo.reverse(userId(authentication), latitude, longitude);
    }

    private Coordinate bias(Double latitude, Double longitude) {
        if (latitude == null || longitude == null) return null;
        return new Coordinate(latitude, longitude);
    }

    private String userId(Authentication authentication) {
        return authentication == null ? null : authentication.getName();
    }

    /** The profile country comes from the access token, never from the client request. */
    private String country(Authentication authentication) {
        return authentication instanceof JwtAuthenticationToken token
                ? token.getToken().getClaimAsString("country")
                : null;
    }
}
