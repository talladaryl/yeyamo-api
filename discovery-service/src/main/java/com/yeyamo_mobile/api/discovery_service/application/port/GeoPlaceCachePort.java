package com.yeyamo_mobile.api.discovery_service.application.port;

import java.util.Optional;

import com.yeyamo_mobile.api.discovery_service.application.geo.PlaceDetails;

/** Short-lived cache of place details, to avoid paying twice for the same address. */
public interface GeoPlaceCachePort {
    Optional<PlaceDetails> get(String placeId, String languageCode);

    void put(PlaceDetails details, String languageCode);
}
