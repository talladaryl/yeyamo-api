package com.yeyamo_mobile.api.event_service.dto;

import java.time.Instant;
import java.util.List;

/**
 * {@code details} porte la liste des champs invalides pour une erreur de validation,
 * et un objet pour les erreurs metier qui le renseignent ({@code details.status}).
 */
public record ErrorResponse(
        String code,
        String message,
        Object details,
        Instant timestamp,
        String correlationId
) {
    public static ErrorResponse of(String code, String message, Object details, String correlationId) {
        return new ErrorResponse(code, message, details == null ? List.of() : details, Instant.now(), correlationId);
    }
}
