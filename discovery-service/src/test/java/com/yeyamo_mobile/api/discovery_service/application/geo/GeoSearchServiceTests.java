package com.yeyamo_mobile.api.discovery_service.application.geo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.discovery_service.application.maps.Coordinate;
import com.yeyamo_mobile.api.discovery_service.application.maps.GeocodeResult;
import com.yeyamo_mobile.api.discovery_service.application.maps.MapsService;
import com.yeyamo_mobile.api.discovery_service.application.port.ExternalMapsPort;
import com.yeyamo_mobile.api.discovery_service.application.port.GeoPlaceCachePort;
import com.yeyamo_mobile.api.discovery_service.application.port.GeoPlacesPort;
import com.yeyamo_mobile.api.discovery_service.application.port.GeoRequestLimiterPort;

class GeoSearchServiceTests {
    private final GeoPlacesPort places = mock(GeoPlacesPort.class);
    private final FakeCache cache = new FakeCache();
    private final CountingLimiter limiter = new CountingLimiter();
    private final ExternalMapsPort externalMaps = mock(ExternalMapsPort.class);
    private final GeoSearchService service =
            new GeoSearchService(places, cache, limiter, new MapsService(externalMaps), "CM", "fr");

    private static final PlaceSuggestion SUGGESTION =
            new PlaceSuggestion("place-1", "Bastos, Yaoundé", "Bastos", "Yaoundé");

    @Test
    void rejectsQueriesShorterThanThreeCharacters() {
        var error = assertThrows(IllegalArgumentException.class,
                () -> service.autocomplete("user-1", "ba", "session-1", "CM", null));
        assertTrue(error.getMessage().contains("3"));
        verify(places, never()).autocomplete(any());
        assertEquals(0, limiter.userChecks);
    }

    @Test
    void rejectsAutocompleteWithoutSessionToken() {
        assertThrows(IllegalArgumentException.class,
                () -> service.autocomplete("user-1", "Bastos", " ", "CM", null));
        verify(places, never()).autocomplete(any());
    }

    @Test
    void usesProfileCountryAndKeepsPositionOutOfTheProviderCallWhenUnknown() {
        when(places.autocomplete(any())).thenReturn(List.of(SUGGESTION));
        service.autocomplete("user-1", "  Bastos  ", "session-1", "fr", null);
        AutocompleteQuery sent = captured();
        assertEquals("Bastos", sent.input());
        assertEquals("FR", sent.countryCode());
        assertEquals("fr", sent.languageCode());
        assertNull(sent.bias());
    }

    @Test
    void fallsBackToTheConfiguredCountryWhenTheTokenCarriesNone() {
        when(places.autocomplete(any())).thenReturn(List.of(SUGGESTION));
        service.autocomplete("user-1", "Bastos", "session-1", null, new Coordinate(3.87, 11.52));
        AutocompleteQuery sent = captured();
        assertEquals("CM", sent.countryCode());
        assertEquals(3.87, sent.bias().latitude());
    }

    @Test
    void servesPlaceDetailsFromTheCacheWithoutPayingTheProviderTwice() {
        PlaceDetails details = new PlaceDetails("place-1", "Bastos, Yaoundé", "Bastos", 3.87, 11.52);
        when(places.details("place-1", "fr", "session-1")).thenReturn(details);
        assertEquals(details, service.place("user-1", "place-1", "session-1"));
        assertSame(details, service.place("user-1", "place-1", "session-1"));
        verify(places).details("place-1", "fr", "session-1");
        assertEquals(1, limiter.dailyChecks); // the cached read costs nothing
        assertEquals(2, limiter.userChecks); // but still counts against the caller allowance
    }

    @Test
    void rejectsPlaceIdentifiersThatAreNotProviderTokens() {
        assertThrows(IllegalArgumentException.class, () -> service.place("user-1", "../../secret", null));
        assertThrows(IllegalArgumentException.class, () -> service.place("user-1", " ", null));
        verify(places, never()).details(anyString(), anyString(), any());
    }

    @Test
    void reverseGeocodingReturnsTheSameShapeAsAChosenSuggestion() {
        when(externalMaps.reverseGeocode(any())).thenReturn(new GeocodeResult("Rue 1.234, Yaoundé", 3.87, 11.52,
                "place-9", Map.of("locality", "Yaoundé")));
        PlaceDetails details = service.reverse("user-1", 3.87, 11.52);
        assertEquals("place-9", details.placeId());
        assertEquals("Rue 1.234, Yaoundé", details.formattedAddress());
        assertEquals("Yaoundé", details.displayName());
        assertEquals(3.87, details.latitude());
        assertEquals(1, limiter.dailyChecks);
    }

    @Test
    void propagatesTheBudgetRefusal() {
        limiter.refuse = true;
        assertThrows(GeoLimitReachedException.class,
                () -> service.autocomplete("user-1", "Bastos", "session-1", "CM", null));
        verify(places, never()).autocomplete(any());
    }

    private AutocompleteQuery captured() {
        var captor = org.mockito.ArgumentCaptor.forClass(AutocompleteQuery.class);
        verify(places).autocomplete(captor.capture());
        return captor.getValue();
    }

    /** Behaves like the Redis cache without needing one. */
    private static final class FakeCache implements GeoPlaceCachePort {
        private final Map<String, PlaceDetails> entries = new HashMap<>();

        public Optional<PlaceDetails> get(String placeId, String languageCode) {
            return Optional.ofNullable(entries.get(languageCode + ":" + placeId));
        }

        public void put(PlaceDetails details, String languageCode) {
            entries.put(languageCode + ":" + details.placeId(), details);
        }
    }

    /** Counts the budget checks so the tests can prove a cached read is not billed. */
    private static final class CountingLimiter implements GeoRequestLimiterPort {
        private final List<String> callers = new ArrayList<>();
        private int userChecks;
        private int dailyChecks;
        private boolean refuse;

        public void checkUser(String userId) {
            userChecks++;
            callers.add(userId);
            if (refuse) throw new GeoLimitReachedException("limite atteinte");
        }

        public void checkDailyBudget() {
            dailyChecks++;
            if (refuse) throw new GeoLimitReachedException("limite atteinte");
        }

        // C6 R1 : les itineraires ont leurs propres compteurs. Ce double ne les
        // sert pas -- la recherche d'adresse ne doit JAMAIS les consommer, et
        // c'est ce que ces deux echecs rendraient visible.
        public void checkRouteUser(String userId) {
            throw new AssertionError("la recherche d'adresse ne doit pas consommer le budget des itinéraires");
        }

        public void checkRouteDailyBudget() {
            throw new AssertionError("la recherche d'adresse ne doit pas consommer le budget des itinéraires");
        }
    }

    @Test
    void identifiesTheCallerForThePerUserAllowance() {
        when(places.autocomplete(any())).thenReturn(List.of(SUGGESTION));
        service.autocomplete("user-42", "Bastos", "session-1", "CM", null);
        assertEquals(List.of("user-42"), limiter.callers);
        assertFalse(limiter.callers.contains(null));
    }
}
