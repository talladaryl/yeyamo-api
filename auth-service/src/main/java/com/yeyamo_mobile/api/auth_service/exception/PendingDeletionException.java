package com.yeyamo_mobile.api.auth_service.exception;

import java.time.Instant;

import org.springframework.http.HttpStatus;

/**
 * Identifiants valides, mais compte en attente de suppression.
 *
 * <p>Porte les deux valeurs dont le mobile a besoin pour proposer la
 * reactivation sans redemander le mot de passe : l'echeance, et un jeton a
 * usage unique. Elle etend {@link ApiException} pour que le code et le statut
 * restent lus par le meme chemin, mais son gestionnaire ajoute ces deux champs
 * au corps standard.</p>
 */
public class PendingDeletionException extends ApiException {

    private final Instant scheduledDeletionAt;
    private final String reactivationToken;

    public PendingDeletionException(Instant scheduledDeletionAt, String reactivationToken) {
        super("ACCOUNT_PENDING_DELETION",
                "Ce compte doit être supprimé. Réactivez-le pour vous connecter.",
                HttpStatus.FORBIDDEN);
        this.scheduledDeletionAt = scheduledDeletionAt;
        this.reactivationToken = reactivationToken;
    }

    public Instant getScheduledDeletionAt() {
        return scheduledDeletionAt;
    }

    public String getReactivationToken() {
        return reactivationToken;
    }
}
