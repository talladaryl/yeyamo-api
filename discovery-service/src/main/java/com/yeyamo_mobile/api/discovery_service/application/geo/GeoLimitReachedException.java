package com.yeyamo_mobile.api.discovery_service.application.geo;

/**
 * Raised when the per-user or the global daily address-search budget is exhausted.
 * Mapped to 429 GEO_LIMIT_REACHED by the web layer.
 */
public class GeoLimitReachedException extends RuntimeException {
    public GeoLimitReachedException(String message) { super(message); }
}
