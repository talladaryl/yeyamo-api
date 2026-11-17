package com.yeyamo_mobile.api.auth_service.models;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Le jeton remis quand une connexion valide tombe sur un compte en attente de
 * suppression.
 *
 * <p>Il tient lieu de preuve que la personne connait ses identifiants, sans
 * ouvrir de session : {@code POST /account/reactivate} est public, et ce jeton
 * est la seule chose qui l'autorise. A usage unique, dix minutes.</p>
 */
@Entity
@Table(name = "account_reactivation_tokens")
public class AccountReactivationToken {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AccountReactivationToken() {
    }

    public static AccountReactivationToken issue(Long userId, String tokenHash, Duration ttl) {
        Instant now = Instant.now();
        AccountReactivationToken token = new AccountReactivationToken();
        token.id = UUID.randomUUID();
        token.userId = userId;
        token.tokenHash = tokenHash;
        token.expiresAt = now.plus(ttl);
        token.createdAt = now;
        return token;
    }

    public boolean usable(Instant now) {
        return consumedAt == null && !expiresAt.isBefore(now);
    }

    public void consume() {
        consumedAt = Instant.now();
    }

    public Long getUserId() {
        return userId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
