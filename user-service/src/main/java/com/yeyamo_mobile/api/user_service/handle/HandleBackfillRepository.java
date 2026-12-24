package com.yeyamo_mobile.api.user_service.handle;

import org.springframework.data.jpa.repository.JpaRepository;

public interface HandleBackfillRepository extends JpaRepository<HandleBackfillEntity, String> {
}
