package com.yeyamo_mobile.api.discovery_service.application.port;

import java.util.List;

import com.yeyamo_mobile.api.discovery_service.application.geo.AutocompleteQuery;
import com.yeyamo_mobile.api.discovery_service.application.geo.PlaceDetails;
import com.yeyamo_mobile.api.discovery_service.application.geo.PlaceSuggestion;

/** Address search provider. The provider key never leaves the server. */
public interface GeoPlacesPort {
    List<PlaceSuggestion> autocomplete(AutocompleteQuery query);

    /** @param sessionToken the token that closes the billing session; may be null. */
    PlaceDetails details(String placeId, String languageCode, String sessionToken);
}
