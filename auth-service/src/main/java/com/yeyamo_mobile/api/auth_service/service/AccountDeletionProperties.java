package com.yeyamo_mobile.api.auth_service.service;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Les delais de la suppression de compte.
 *
 * <p>{@code gracePeriod} est la seule valeur qui change entre la production
 * (30 jours) et un poste local (cinq minutes, par
 * {@code docker-compose.override.yml}) : tout le reste est fixe par les regles
 * fonctionnelles.</p>
 */
@ConfigurationProperties(prefix = "yeyamo.account-deletion")
public record AccountDeletionProperties(
        Duration gracePeriod,
        Duration codeTtl,
        Duration resendDelay,
        Duration sendWindow,
        Integer maxAttempts,
        Integer maxSendsPerWindow,
        Duration reactivationTokenTtl,
        Integer purgeBatchSize) {

    public AccountDeletionProperties {
        gracePeriod = gracePeriod == null ? Duration.ofDays(30) : gracePeriod;
        codeTtl = codeTtl == null ? Duration.ofMinutes(10) : codeTtl;
        resendDelay = resendDelay == null ? Duration.ofSeconds(60) : resendDelay;
        sendWindow = sendWindow == null ? Duration.ofHours(1) : sendWindow;
        maxAttempts = maxAttempts == null ? 5 : maxAttempts;
        maxSendsPerWindow = maxSendsPerWindow == null ? 3 : maxSendsPerWindow;
        reactivationTokenTtl = reactivationTokenTtl == null ? Duration.ofMinutes(10) : reactivationTokenTtl;
        purgeBatchSize = purgeBatchSize == null ? 50 : purgeBatchSize;
        if (gracePeriod.isNegative() || gracePeriod.isZero()) {
            throw new IllegalStateException("yeyamo.account-deletion.grace-period must be positive");
        }
    }

    /** Minutes entieres, pour le texte de l'e-mail. */
    public int codeTtlMinutes() {
        return Math.max(1, (int) codeTtl.toMinutes());
    }
}
