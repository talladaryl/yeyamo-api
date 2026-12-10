package com.yeyamo_mobile.api.discovery_service.application.geo;

/** The minimal address detail the mobile application needs: a label and a position. */
public record PlaceDetails(String placeId, String formattedAddress, String displayName, double latitude,
        double longitude) {}
