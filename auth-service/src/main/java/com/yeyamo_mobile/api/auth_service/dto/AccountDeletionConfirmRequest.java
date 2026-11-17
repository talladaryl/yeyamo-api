package com.yeyamo_mobile.api.auth_service.dto;

import com.yeyamo_mobile.api.auth_service.enums.AccountDeletionReason;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Corps de la confirmation.
 *
 * <p>La raison est facultative et n'est jamais bloquante : une valeur inconnue
 * est refusee par Jackson avant d'atteindre le service, ce qui est le
 * comportement voulu — le mobile n'envoie que les cinq valeurs de
 * l'enumeration.</p>
 */
public record AccountDeletionConfirmRequest(
        @NotBlank @Pattern(regexp = "\\d{6}", message = "Le code comporte six chiffres") String code,
        AccountDeletionReason reason) {
}
