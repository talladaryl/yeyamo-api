package com.yeyamo_mobile.api.auth_service.models;

import java.time.Duration;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Le code a six chiffres d'une demande de suppression.
 *
 * <p>Une seule ligne par compte, identifiee par le compte lui-meme : demander
 * un nouveau code reecrit celle-ci, ce qui invalide le precedent sans laisser
 * d'historique. {@code codeHash} porte un SHA-256 ; le code en clair n'existe
 * qu'entre sa generation et son envoi.</p>
 */
@Entity
@Table(name = "account_deletion_codes")
public class AccountDeletionCode {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "code_hash", nullable = false, length = 64)
    private String codeHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "sent_count", nullable = false)
    private int sentCount;

    @Column(name = "window_started_at", nullable = false)
    private Instant windowStartedAt;

    @Column(name = "last_sent_at", nullable = false)
    private Instant lastSentAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AccountDeletionCode() {
    }

    public static AccountDeletionCode first(Long userId, String codeHash, Duration ttl) {
        Instant now = Instant.now();
        AccountDeletionCode code = new AccountDeletionCode();
        code.userId = userId;
        code.codeHash = codeHash;
        code.expiresAt = now.plus(ttl);
        code.attempts = 0;
        code.sentCount = 1;
        code.windowStartedAt = now;
        code.lastSentAt = now;
        code.createdAt = now;
        return code;
    }

    /**
     * Remplace le code et compte un envoi de plus.
     *
     * <p>La fenetre repart a zero quand la precedente est passee : le compteur
     * d'envois porte sur une heure glissante, pas sur la vie du compte.</p>
     */
    public void renew(String nextCodeHash, Duration ttl, Duration window) {
        Instant now = Instant.now();
        if (windowStartedAt.plus(window).isBefore(now)) {
            windowStartedAt = now;
            sentCount = 0;
        }
        codeHash = nextCodeHash;
        expiresAt = now.plus(ttl);
        attempts = 0;
        sentCount += 1;
        lastSentAt = now;
        consumedAt = null;
    }

    public boolean expired(Instant now) {
        return expiresAt.isBefore(now);
    }

    public boolean consumed() {
        return consumedAt != null;
    }

    public boolean matches(String candidateHash) {
        return codeHash.equals(candidateHash);
    }

    public int registerFailedAttempt() {
        attempts += 1;
        return attempts;
    }

    public void consume() {
        consumedAt = Instant.now();
    }

    /** Vrai quand la fenetre courante a deja epuise son quota d'envois. */
    public boolean sendQuotaReached(Duration window, int maxSends) {
        Instant now = Instant.now();
        if (windowStartedAt.plus(window).isBefore(now)) return false;
        return sentCount >= maxSends;
    }

    public Instant resendAvailableAt(Duration resendDelay) {
        return lastSentAt.plus(resendDelay);
    }

    public Long getUserId() {
        return userId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public int getSentCount() {
        return sentCount;
    }

    public Instant getWindowStartedAt() {
        return windowStartedAt;
    }

    public Instant getLastSentAt() {
        return lastSentAt;
    }
}
