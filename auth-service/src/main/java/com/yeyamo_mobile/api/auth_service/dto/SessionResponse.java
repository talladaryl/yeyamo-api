package com.yeyamo_mobile.api.auth_service.dto;

import java.time.Instant;

public record SessionResponse(
        Long id,
        Instant expiresAt,
        Instant revokedAt,
        boolean active
) {
}
