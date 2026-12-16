package com.yeyamo_mobile.api.discovery_service.infrastructure.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.yeyamo_mobile.api.discovery_service.application.geo.GeoSearchService;
import com.yeyamo_mobile.api.discovery_service.application.maps.Coordinate;
import com.yeyamo_mobile.api.discovery_service.application.maps.RouteException;
import com.yeyamo_mobile.api.discovery_service.application.maps.RouteResult;
import com.yeyamo_mobile.api.discovery_service.application.maps.RouteService;
import com.yeyamo_mobile.api.discovery_service.application.maps.TravelMode;

/**
 * {@code GET /api/v1/geo/route} : statuts, codes et corps (C6 R1).
 *
 * <p>Ce que ces tests fixent est le CONTRAT que l'ecran de trajet du mobile
 * lira : trois codes distincts, trois statuts, et un corps qui ne porte ni la
 * cle du fournisseur ni rien d'autre que le trajet. L'application choisit son
 * repli a vol d'oiseau sur le code ; un 500 ne lui apprendrait rien, et c'est
 * pourquoi aucun chemin ne doit y mener.</p>
 *
 * <p>Le service d'itineraire est double : rien ne part chez Google.</p>
 */
class RouteEndpointTests {

    private final RouteService routes = mock(RouteService.class);
    private final GeoSearchService geo = mock(GeoSearchService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new GeoController(geo, routes))
            .setControllerAdvice(new ApiExceptionHandler())
            .build();

    private static final String PATH = "/api/v1/geo/route";
    private static final String YAOUNDE_TO_DOUALA =
            "?originLat=3.8480&originLng=11.5021&destinationLat=4.0511&destinationLng=9.7679";

    @Test
    @DisplayName("200 : distance, duree et trace encodee")
    void aRouteIsReturned() throws Exception {
        when(routes.route(any(), any(), any(), any(), any(), any())).thenReturn(new RouteResult(248_000, 12_600,
                "a~l~Fjk~uOwHJy@P", new Coordinate(3.8480, 11.5021), new Coordinate(4.0511, 9.7679)));

        mvc.perform(get(PATH + YAOUNDE_TO_DOUALA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.distanceMeters").value(248_000))
                .andExpect(jsonPath("$.durationSeconds").value(12_600))
                .andExpect(jsonPath("$.encodedPolyline").value("a~l~Fjk~uOwHJy@P"))
                .andExpect(jsonPath("$.origin.latitude").value(3.8480))
                .andExpect(jsonPath("$.destination.longitude").value(9.7679));
    }

    @Test
    @DisplayName("La reponse ne porte aucune cle de fournisseur")
    void theResponseCarriesNoProviderKey() throws Exception {
        when(routes.route(any(), any(), any(), any(), any(), any())).thenReturn(new RouteResult(1_000, 120,
                "abc", new Coordinate(3.8480, 11.5021), new Coordinate(4.0511, 9.7679)));

        String body = mvc.perform(get(PATH + YAOUNDE_TO_DOUALA))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andReturn().getResponse().getContentAsString();

        org.junit.jupiter.api.Assertions.assertFalse(body.toLowerCase(java.util.Locale.ROOT).contains("key"),
                () -> "le corps ne doit porter aucune clé : " + body);
    }

    @Test
    @DisplayName("Le mode voyage tel quel, en majuscules")
    void theTravelModeIsPassedThrough() throws Exception {
        when(routes.route(any(), any(), any(), any(), any(), eq(TravelMode.WALK)))
                .thenReturn(new RouteResult(850, 600, "abc",
                        new Coordinate(3.8480, 11.5021), new Coordinate(3.8500, 11.5030)));

        mvc.perform(get(PATH + YAOUNDE_TO_DOUALA + "&mode=walk"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.distanceMeters").value(850));
    }

    @Test
    @DisplayName("429 ROUTE_LIMIT_REACHED quand un budget est epuise")
    void anExhaustedBudgetIsFourTwentyNine() throws Exception {
        when(routes.route(any(), any(), any(), any(), any(), any()))
                .thenThrow(RouteException.limitReached("Trop d’itinéraires demandés. Patientez une minute."));

        mvc.perform(get(PATH + YAOUNDE_TO_DOUALA))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ROUTE_LIMIT_REACHED"))
                .andExpect(jsonPath("$.status").value(429));
    }

    @Test
    @DisplayName("404 ROUTE_NOT_FOUND quand il n'y a pas de trajet")
    void noRouteIsFourOhFour() throws Exception {
        when(routes.route(any(), any(), any(), any(), any(), any())).thenThrow(RouteException.notFound());

        mvc.perform(get(PATH + YAOUNDE_TO_DOUALA))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"));
    }

    @Test
    @DisplayName("503 ROUTE_UNAVAILABLE quand le fournisseur se tait")
    void aSilentProviderIsFiveOhThree() throws Exception {
        when(routes.route(any(), any(), any(), any(), any(), any())).thenThrow(RouteException.unavailable());

        mvc.perform(get(PATH + YAOUNDE_TO_DOUALA))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ROUTE_UNAVAILABLE"));
    }

    @Test
    @DisplayName("400 quand une coordonnee manque, sans appeler le service")
    void aMissingCoordinateIsFourHundred() throws Exception {
        mvc.perform(get(PATH + "?originLat=3.8480&originLng=11.5021&destinationLat=4.0511"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        verifyNoInteractions(routes);
    }

    @Test
    @DisplayName("400 quand une coordonnee est illisible")
    void anUnreadableCoordinateIsFourHundred() throws Exception {
        mvc.perform(get(PATH + "?originLat=abc&originLng=11.5021&destinationLat=4.0511&destinationLng=9.7679"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        verifyNoInteractions(routes);
    }

    @Test
    @DisplayName("400 sur un mode inconnu : pas de repli silencieux")
    void anUnknownModeIsFourHundred() throws Exception {
        mvc.perform(get(PATH + YAOUNDE_TO_DOUALA + "&mode=TELEPORT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        verifyNoInteractions(routes);
    }

    @Test
    @DisplayName("Une coordonnee hors bornes refusee par le service reste un 400")
    void anOutOfRangeCoordinateIsFourHundred() throws Exception {
        when(routes.route(any(), any(), any(), any(), any(), any()))
                .thenThrow(new IllegalArgumentException("Les coordonnées de départ sont hors limites"));

        mvc.perform(get(PATH + "?originLat=91&originLng=11.5021&destinationLat=4.0511&destinationLng=9.7679"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("Les lectures d'adresse existantes ne sont pas touchees")
    void theExistingGeoReadsStillAnswer() throws Exception {
        when(geo.autocomplete(any(), anyString(), anyString(), any(), any())).thenReturn(java.util.List.of());

        mvc.perform(get("/api/v1/geo/autocomplete?input=Bastos&sessionToken=s-1"))
                .andExpect(status().isOk());
    }
}
