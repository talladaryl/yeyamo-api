package com.yeyamo_mobile.api.catalog_service.infrastructure.persistence;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
@Configuration
@EnableJpaRepositories(
        basePackages = { "com.yeyamo_mobile.api.catalog_service.infrastructure",
                "com.yeyamo_mobile.api.catalog_service.partner" },
        considerNestedRepositories = true)
public class ArtworkJpaConfig {}
