package com.yeyamo_mobile.api.auth_service.event;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UserIdentityBackfillRepository extends JpaRepository<UserIdentityBackfillEntity, String> {
}
