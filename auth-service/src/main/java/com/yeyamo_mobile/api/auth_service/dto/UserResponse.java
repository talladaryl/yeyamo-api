package com.yeyamo_mobile.api.auth_service.dto;

import java.time.Instant;
import java.util.Set;

import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.enums.AccountType;

public record UserResponse(
        Long id,
        String email,
        String phone,
        UserStatus status,
        Set<String> roles,
        Set<String> permissions,
        Set<String> scopes,
        // Instant, et non LocalDateTime : le mobile lit « createdAt » et une
        // date sans suffixe Z y est interpretee dans le fuseau du telephone.
        Instant createdAt,
        Instant emailVerifiedAt,
        AccountType accountType
) {
}
