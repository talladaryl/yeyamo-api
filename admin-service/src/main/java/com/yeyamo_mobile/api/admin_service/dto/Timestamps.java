package com.yeyamo_mobile.api.admin_service.dto;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * The one conversion that turns a stored timestamp into a wire timestamp.
 *
 * <p>The columns hold {@code TIMESTAMP} without a zone and the entities map
 * them to {@code LocalDateTime}, which Jackson writes as
 * {@code 2026-11-16T14:48:24.804} — no {@code Z}, no offset. JavaScript
 * reads such a string as *local* time, so the mobile client showed every one of
 * these dates shifted by the device's offset.</p>
 *
 * <p>The offset applied here is UTC, and that is not a guess: the containers run
 * with no {@code TZ} on {@code eclipse-temurin:21-jre-jammy}, Hibernate is
 * configured with {@code hibernate.jdbc.time_zone=UTC}, and every write goes
 * through {@code LocalDateTime.now()} inside that JVM. Nothing is changed in
 * the database or in the entities: only the response contract moves.</p>
 */
public final class Timestamps {
    private Timestamps() {
    }

    /** The stored instant, or {@code null} when the column is empty. */
    public static Instant utc(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
