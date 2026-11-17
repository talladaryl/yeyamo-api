
package com.yeyamo_mobile.api.auth_service.enums;

public enum UserStatus{
    PENDING,
    ACTIVE,
    SUSPENDED,
    BLOCKED,
    DEACTIVATED,
    LOCKED,
    BANNED,
    INACTIVE,
    /**
     * Suppression demandee et confirmee, effacement a venir.
     *
     * <p>Statut distinct de DEACTIVATED : il porte une echeance
     * ({@code deletion_scheduled_at}) et une connexion valide pendant le delai
     * ouvre la reactivation au lieu d'une session.</p>
     */
    PENDING_DELETION,
    DELETED
}
