package com.yeyamo_mobile.api.partner_service.interfaces.rest;

import java.time.Instant;
import java.util.List;

/**
 * {@code details} porte la liste des champs invalides pour une erreur de validation,
 * et un objet pour les erreurs metier qui le renseignent ({@code details.missing}).
 */
public record ErrorResponse(String code, String message, Object details, Instant timestamp, String correlationId) {
    public static ErrorResponse of(String code, String message, Object details, String correlationId) {
        return new ErrorResponse(code, message, details == null ? List.of() : details, Instant.now(),
                correlationId == null ? "" : correlationId);
    }

    public record FieldError(String field, String message) {}
}
