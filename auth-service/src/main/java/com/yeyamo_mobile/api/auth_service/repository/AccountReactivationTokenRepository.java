package com.yeyamo_mobile.api.auth_service.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.yeyamo_mobile.api.auth_service.models.AccountReactivationToken;

public interface AccountReactivationTokenRepository extends JpaRepository<AccountReactivationToken, UUID> {
    Optional<AccountReactivationToken> findByTokenHash(String tokenHash);

    void deleteByUserId(Long userId);
}
