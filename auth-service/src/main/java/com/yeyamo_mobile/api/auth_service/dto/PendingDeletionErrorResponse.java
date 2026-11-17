package com.yeyamo_mobile.api.auth_service.dto;

import java.time.Instant;
import java.util.List;

/**
 * Le corps d'erreur standard, plus ce qu'il faut pour reactiver.
 *
 * <p>Les cinq premiers champs sont exactement ceux de {@link ErrorResponse},
 * dans le meme ordre : le normaliseur du mobile
 * ({@code src/services/api/errors.ts}) continue de lire {@code code},
 * {@code message} et {@code details} sans rien savoir des deux derniers.</p>
 */
public record PendingDeletionErrorResponse(
        String code,
        String message,
        List<FieldErrorResponse> details,
        Instant timestamp,
        String correlationId,
        Instant scheduledDeletionAt,
        String reactivationToken) {

    public static PendingDeletionErrorResponse of(String code, String message, String correlationId,
            Instant scheduledDeletionAt, String reactivationToken) {
        return new PendingDeletionErrorResponse(code, message, List.of(), Instant.now(), correlationId,
                scheduledDeletionAt, reactivationToken);
    }
}
