package com.yeyamo_mobile.api.auth_service.dto;

import java.time.Instant;

public record AdminUserSessionResponse(
        Long sessionId,
        String device,
        String ipMasked,
        Instant createdAt,
        Instant lastSeenAt,
        Instant expiresAt,
        boolean active) {
}
