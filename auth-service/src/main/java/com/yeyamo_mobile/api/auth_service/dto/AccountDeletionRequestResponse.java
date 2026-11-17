package com.yeyamo_mobile.api.auth_service.dto;

import java.time.Instant;

/** Reponse 202 de la demande de code. */
public record AccountDeletionRequestResponse(Instant expiresAt, Instant resendAvailableAt) {
}
