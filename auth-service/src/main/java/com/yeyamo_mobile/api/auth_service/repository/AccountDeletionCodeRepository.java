package com.yeyamo_mobile.api.auth_service.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.yeyamo_mobile.api.auth_service.models.AccountDeletionCode;

public interface AccountDeletionCodeRepository extends JpaRepository<AccountDeletionCode, Long> {
    void deleteByUserId(Long userId);
}
