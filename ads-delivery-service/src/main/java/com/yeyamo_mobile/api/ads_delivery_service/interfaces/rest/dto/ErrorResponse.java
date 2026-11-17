package com.yeyamo_mobile.api.ads_delivery_service.interfaces.rest.dto;

import java.time.Instant;
import java.util.List;

/**
 * Error payload of ads-delivery-service.
 *
 * <p>Deliberately identical, field for field, to
 * {@code user-service}'s {@code ErrorResponse}: the mobile client reads
 * {@code code}, {@code message} and {@code details} through a single
 * normaliser ({@code src/services/api/errors.ts}), and this service used to
 * answer with Spring's default body, which carries no {@code code} at all.</p>
 */
public record ErrorResponse(String code, String message, List<FieldErrorResponse> details, Instant timestamp,
        String correlationId) {
    public static ErrorResponse of(String code, String message, List<FieldErrorResponse> details, String correlationId) {
        return new ErrorResponse(code, message, details, Instant.now(), correlationId == null ? "" : correlationId);
    }
}
