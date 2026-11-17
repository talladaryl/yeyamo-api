package com.yeyamo_mobile.api.auth_service.dto;

import java.time.Instant;

/** Reponse 200 de la confirmation : la date a laquelle tout sera efface. */
public record AccountDeletionConfirmResponse(Instant scheduledDeletionAt) {
}
