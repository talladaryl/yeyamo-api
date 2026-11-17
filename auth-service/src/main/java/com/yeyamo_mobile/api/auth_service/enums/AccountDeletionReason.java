package com.yeyamo_mobile.api.auth_service.enums;

/**
 * Pourquoi la personne part. Facultatif, jamais bloquant.
 *
 * <p>Conserve avec la demande pour le produit ; aucune de ces valeurs ne change
 * le traitement, et aucune n'est exposee a un autre service.</p>
 */
public enum AccountDeletionReason {
    NOT_USEFUL,
    PRIVACY,
    TOO_MANY_NOTIFICATIONS,
    OTHER_ACCOUNT,
    OTHER
}
