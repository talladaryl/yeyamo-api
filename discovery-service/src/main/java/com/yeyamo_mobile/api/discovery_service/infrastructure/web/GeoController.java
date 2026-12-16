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
import com.yeyamo_mobile.api.discovery_service.application.maps.RouteResult;
import com.yeyamo_mobile.api.discovery_service.application.maps.RouteService;
import com.yeyamo_mobile.api.discovery_service.application.maps.TravelMode;

/**
 * Address search for the mobile application. The provider key stays on the server; the client only
 * ever sees suggestions and resolved addresses.
 */
@RestController
@RequestMapping("/api/v1/geo")
public class GeoController {
    private final GeoSearchService geo;
    private final RouteService routes;

    public GeoController(GeoSearchService geo, RouteService routes) {
        this.geo = geo;
        this.routes = routes;
    }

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

    /**
     * Le trajet entre deux points, en voiture ou a pied (C6 R1).
     *
     * <p>En GET et non en POST, contrairement a {@code /api/v1/maps/route} :
     * l'application ouvre l'ecran de trajet, l'affiche, revient ; un GET est
     * rejouable, lisible dans un journal d'acces et compatible avec tout ce qui
     * met des reponses en cache sur le chemin. Le corps de la reponse est celui
     * de {@code RouteResult} -- distance, duree, trace encodee, et les deux
     * points tels qu'ils ont ete demandes.</p>
     *
     * <p>Les quatre coordonnees sont obligatoires ; {@code mode} vaut
     * {@code DRIVE} par defaut. La cle Google ne figure ni dans la requete, ni
     * dans la reponse, ni dans aucun journal.</p>
     */
    @GetMapping("/route")
    public RouteResult route(@RequestParam(name = "originLat") Double originLatitude,
            @RequestParam(name = "originLng") Double originLongitude,
            @RequestParam(name = "destinationLat") Double destinationLatitude,
            @RequestParam(name = "destinationLng") Double destinationLongitude,
            @RequestParam(required = false) String mode,
            Authentication authentication) {
        return routes.route(userId(authentication), originLatitude, originLongitude,
                destinationLatitude, destinationLongitude, travelMode(mode));
    }

    /** Un mode inconnu est un defaut de requete, pas une marche a pied silencieuse. */
    private TravelMode travelMode(String mode) {
        if (mode == null || mode.isBlank()) return TravelMode.DRIVE;
        try {
            return TravelMode.valueOf(mode.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new IllegalArgumentException("Mode de déplacement inconnu : attendu DRIVE ou WALK");
        }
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
