package com.yeyamo_mobile.api.discovery_service.application.geo;

/** One address suggestion, as returned to the mobile application. */
public record PlaceSuggestion(String placeId, String description, String mainText, String secondaryText) {}
