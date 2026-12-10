package com.yeyamo_mobile.api.discovery_service.application.geo;

import com.yeyamo_mobile.api.discovery_service.application.maps.Coordinate;

/**
 * An address-autocomplete request, already validated.
 *
 * @param bias optional position the results are biased towards; null when the user position is unknown.
 */
public record AutocompleteQuery(String input, String sessionToken, String countryCode, String languageCode,
        Coordinate bias) {}
