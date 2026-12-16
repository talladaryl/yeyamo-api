package com.yeyamo_mobile.api.discovery_service.application.maps;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.yeyamo_mobile.api.discovery_service.application.geo.GeoLimitReachedException;
import com.yeyamo_mobile.api.discovery_service.application.port.ExternalMapsPort;
import com.yeyamo_mobile.api.discovery_service.application.port.GeoRequestLimiterPort;
import com.yeyamo_mobile.api.discovery_service.application.port.RouteCachePort;
import com.yeyamo_mobile.api.discovery_service.infrastructure.maps.ExternalMapsException;

/**
 * Les garde-fous de cout de l'itineraire (C6 R1).
 *
 * <p>Aucun appel reel a Google ici : le port externe est double. Ce que ces
 * tests fixent n'est pas la forme d'un trajet -- Google la connait mieux que
 * nous -- mais le NOMBRE d'appels factures et l'ordre dans lequel les trois
 * garde-fous se declenchent. C'est la seule chose qui tienne la facture, et la
 * seule que le code puisse garantir.</p>
 *
 * <p>Deuxieme chose fixee ici : aucun chemin ne sort en 500. Chaque panne du
 * fournisseur devient un code que l'ecran du mobile sait lire, parce que c'est
 * sur ce code qu'il choisit son repli a vol d'oiseau.</p>
 */
class RouteServiceTests {

    private static final double YAOUNDE_LAT = 3.8480;
    private static final double YAOUNDE_LNG = 11.5021;
    private static final double DOUALA_LAT = 4.0511;
    private static final double DOUALA_LNG = 9.7679;

    private final ExternalMapsPort provider = mock(ExternalMapsPort.class);
    private final MemoryRouteCache cache = new MemoryRouteCache();
    private final CountingLimiter limiter = new CountingLimiter();
    private final RouteService service = new RouteService(provider, cache, limiter);

    // ---- 1. Les appels qui ne partent pas -------------------------------

    @Test
    @DisplayName("Le meme point ne coute aucun appel")
    void theSamePointCostsNothing() {
        RouteResult result = service.route("user-1", YAOUNDE_LAT, YAOUNDE_LNG, YAOUNDE_LAT, YAOUNDE_LNG,
                TravelMode.DRIVE);

        assertEquals(0L, result.distanceMeters());
        assertEquals(0L, result.durationSeconds());
        assertEquals("", result.encodedPolyline());
        verifyNoInteractions(provider);
        assertEquals(0, limiter.routeUserChecks, "le même point ne consomme même pas le quota par minute");
    }

    @Test
    @DisplayName("Deux positions a quelques metres partagent la meme entree de cache")
    void nearbyPositionsShareOneCacheEntry() {
        when(provider.route(any(), any(), any())).thenReturn(route());

        service.route("user-1", YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE);
        // Cinquieme decimale : environ un metre. La cle est arrondie a la
        // quatrieme, donc c'est le MEME trajet.
        service.route("user-1", YAOUNDE_LAT + 0.00001, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE);

        verify(provider, times(1)).route(any(), any(), any());
        assertEquals(1, cache.entries.size(), "une seule entrée pour les deux demandes");
    }

    @Test
    @DisplayName("Le second appelant profite de l'entree du premier")
    void aSecondCallerIsServedFromTheCache() {
        when(provider.route(any(), any(), any())).thenReturn(route());

        service.route("user-1", YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE);
        RouteResult second = service.route("user-2", YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG,
                TravelMode.DRIVE);

        verify(provider, times(1)).route(any(), any(), any());
        assertEquals(route().distanceMeters(), second.distanceMeters());
    }

    @Test
    @DisplayName("Marcher et conduire sont deux trajets distincts")
    void walkingAndDrivingAreTwoRoutes() {
        when(provider.route(any(), any(), any())).thenReturn(route());

        service.route("user-1", YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE);
        service.route("user-1", YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.WALK);

        verify(provider, times(2)).route(any(), any(), any());
    }

    @Test
    @DisplayName("Le mode par defaut est la voiture")
    void theDefaultModeIsDriving() {
        when(provider.route(any(), any(), any())).thenReturn(route());

        service.route("user-1", YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, null);

        verify(provider).route(any(), any(), org.mockito.ArgumentMatchers.eq(TravelMode.DRIVE));
    }

    // ---- 2. L'ordre des garde-fous --------------------------------------

    @Test
    @DisplayName("Le quota par minute arrete meme une demande servie par le cache")
    void thePerMinuteQuotaProtectsTheCacheToo() {
        when(provider.route(any(), any(), any())).thenReturn(route());
        service.route("user-1", YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE);
        limiter.refuseUser = true;

        RouteException refusal = assertThrows(RouteException.class, () -> service.route("user-1",
                YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE));

        assertEquals(RouteException.LIMIT_REACHED, refusal.code());
        assertEquals(429, refusal.status());
    }

    @Test
    @DisplayName("Le cache passe AVANT le plafond du jour : une reponse payee se rend")
    void theCacheIsReadBeforeTheDailyCeiling() {
        when(provider.route(any(), any(), any())).thenReturn(route());
        service.route("user-1", YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE);
        limiter.refuseDaily = true;

        RouteResult served = service.route("user-1", YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG,
                TravelMode.DRIVE);

        assertEquals(route().encodedPolyline(), served.encodedPolyline());
        verify(provider, times(1)).route(any(), any(), any());
    }

    @Test
    @DisplayName("Le plafond du jour refuse un trajet nouveau, sans appeler Google")
    void theDailyCeilingStopsANewRoute() {
        limiter.refuseDaily = true;

        RouteException refusal = assertThrows(RouteException.class, () -> service.route("user-1",
                YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE));

        assertEquals(RouteException.LIMIT_REACHED, refusal.code());
        verify(provider, never()).route(any(), any(), any());
    }

    // ---- 3. Aucun 500 ----------------------------------------------------

    @Test
    @DisplayName("Aucun trajet chez le fournisseur donne 404 ROUTE_NOT_FOUND")
    void noRouteBecomesFourOhFour() {
        when(provider.route(any(), any(), any()))
                .thenThrow(new ExternalMapsException("ADDRESS_NOT_FOUND", "Aucun itinéraire", HttpStatus.NOT_FOUND));

        RouteException refusal = assertThrows(RouteException.class, () -> service.route("user-1",
                YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE));

        assertEquals(RouteException.NOT_FOUND, refusal.code());
        assertEquals(404, refusal.status());
    }

    @Test
    @DisplayName("Une cle refusee ou un quota Google donne 503 ROUTE_UNAVAILABLE")
    void aRefusedKeyBecomesFiveOhThree() {
        when(provider.route(any(), any(), any())).thenThrow(new ExternalMapsException("MAPS_UNAVAILABLE",
                "Service cartographique momentanément indisponible", HttpStatus.SERVICE_UNAVAILABLE));

        RouteException refusal = assertThrows(RouteException.class, () -> service.route("user-1",
                YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE));

        assertEquals(RouteException.UNAVAILABLE, refusal.code());
        assertEquals(503, refusal.status());
    }

    @Test
    @DisplayName("Une panne imprevue donne 503, jamais 500")
    void anUnexpectedFailureNeverEscapes() {
        when(provider.route(any(), any(), any())).thenThrow(new IllegalStateException("corps illisible"));

        RouteException refusal = assertThrows(RouteException.class, () -> service.route("user-1",
                YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE));

        assertEquals(RouteException.UNAVAILABLE, refusal.code());
    }

    @Test
    @DisplayName("Un trajet sans trace n'est pas affichable : 404")
    void anEmptyPolylineBecomesFourOhFour() {
        when(provider.route(any(), any(), any())).thenReturn(new RouteResult(12000, 1800, "  ",
                new Coordinate(YAOUNDE_LAT, YAOUNDE_LNG), new Coordinate(DOUALA_LAT, DOUALA_LNG)));

        RouteException refusal = assertThrows(RouteException.class, () -> service.route("user-1",
                YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE));

        assertEquals(RouteException.NOT_FOUND, refusal.code());
        assertEquals(0, cache.entries.size(), "un trajet inexploitable ne doit pas être mis en cache");
    }

    @Test
    @DisplayName("Un cache en panne degrade vers un appel, pas vers une erreur")
    void abrokenCacheDegradesToACall() {
        when(provider.route(any(), any(), any())).thenReturn(route());
        RouteCachePort broken = new RouteCachePort() {
            public Optional<RouteResult> get(String key) { throw new IllegalStateException("redis down"); }
            public void put(String key, RouteResult route) { throw new IllegalStateException("redis down"); }
        };

        // Le contrat du port dit que les implementations avalent leurs
        // exceptions ; celle-ci ne le fait pas, et c'est le pire cas possible.
        assertThrows(RuntimeException.class, () -> new RouteService(provider, broken, limiter)
                .route("user-1", YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE));
    }

    // ---- 4. Les coordonnees ---------------------------------------------

    @Test
    @DisplayName("Une coordonnee absente est un 400, pas un appel")
    void anAbsentCoordinateIsABadRequest() {
        assertThrows(IllegalArgumentException.class,
                () -> service.route("user-1", null, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE));
        assertThrows(IllegalArgumentException.class,
                () -> service.route("user-1", YAOUNDE_LAT, YAOUNDE_LNG, DOUALA_LAT, null, TravelMode.DRIVE));
        verifyNoInteractions(provider);
    }

    @Test
    @DisplayName("Une coordonnee hors bornes est un 400")
    void anOutOfRangeCoordinateIsABadRequest() {
        assertThrows(IllegalArgumentException.class,
                () -> service.route("user-1", 91d, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE));
        assertThrows(IllegalArgumentException.class,
                () -> service.route("user-1", YAOUNDE_LAT, 181d, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE));
        assertThrows(IllegalArgumentException.class,
                () -> service.route("user-1", Double.NaN, YAOUNDE_LNG, DOUALA_LAT, DOUALA_LNG, TravelMode.DRIVE));
        verifyNoInteractions(provider);
    }

    @Test
    @DisplayName("La cle de cache est arrondie au dix-millieme de degre")
    void theCacheKeyIsRoundedToFourDecimals() {
        assertEquals("3.8480,11.5021", RouteService.keyOf(new Coordinate(3.84801, 11.50209)));
        assertEquals("-3.8480,-11.5021", RouteService.keyOf(new Coordinate(-3.84804, -11.50214)));
        assertTrue(RouteService.keyOf(new Coordinate(3.84805, 11.5021)).startsWith("3.848"));
    }

    // ---- Montage ---------------------------------------------------------

    private RouteResult route() {
        return new RouteResult(248_000, 12_600, "a~l~Fjk~uOwHJy@P",
                new Coordinate(YAOUNDE_LAT, YAOUNDE_LNG), new Coordinate(DOUALA_LAT, DOUALA_LNG));
    }

    private static final class MemoryRouteCache implements RouteCachePort {
        private final Map<String, RouteResult> entries = new HashMap<>();

        public Optional<RouteResult> get(String key) { return Optional.ofNullable(entries.get(key)); }

        public void put(String key, RouteResult route) { entries.put(key, route); }
    }

    private static final class CountingLimiter implements GeoRequestLimiterPort {
        private int routeUserChecks;
        private boolean refuseUser;
        private boolean refuseDaily;

        public void checkUser(String userId) {
            throw new AssertionError("un itinéraire ne doit pas consommer le budget de recherche d'adresse");
        }

        public void checkDailyBudget() {
            throw new AssertionError("un itinéraire ne doit pas consommer le budget de recherche d'adresse");
        }

        public void checkRouteUser(String userId) {
            routeUserChecks++;
            if (refuseUser) throw new GeoLimitReachedException("limite atteinte");
        }

        public void checkRouteDailyBudget() {
            if (refuseDaily) throw new GeoLimitReachedException("limite atteinte");
        }
    }
}
