package com.yeyamo_mobile.api.auth_service.dto;

import jakarta.validation.constraints.NotBlank;

/** Corps de la reactivation. Le jeton vient de la reponse 403 de la connexion. */
public record ReactivateAccountRequest(@NotBlank String reactivationToken) {
}
