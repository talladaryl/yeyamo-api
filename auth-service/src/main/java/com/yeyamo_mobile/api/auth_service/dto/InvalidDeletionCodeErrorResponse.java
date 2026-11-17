package com.yeyamo_mobile.api.auth_service.dto;

import java.time.Instant;
import java.util.List;

/**
 * Le corps d'erreur standard, plus le nombre d'essais restants.
 *
 * <p>Les cinq premiers champs sont ceux de {@link ErrorResponse}, dans le meme
 * ordre : le normaliseur du mobile continue de les lire sans rien savoir du
 * sixieme.</p>
 */
public record InvalidDeletionCodeErrorResponse(
        String code,
        String message,
        List<FieldErrorResponse> details,
        Instant timestamp,
        String correlationId,
        int attemptsLeft) {

    public static InvalidDeletionCodeErrorResponse of(String code, String message, String correlationId,
            int attemptsLeft) {
        return new InvalidDeletionCodeErrorResponse(code, message, List.of(), Instant.now(), correlationId,
                attemptsLeft);
    }
}
