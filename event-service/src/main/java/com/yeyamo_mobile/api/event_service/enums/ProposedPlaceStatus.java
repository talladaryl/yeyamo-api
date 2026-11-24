package com.yeyamo_mobile.api.event_service.enums;

/**
 * L'etat d'un lieu propose depuis un evenement.
 *
 * <p>L'evenement reste visible quelle que soit cette valeur : seul le lieu attend une
 * decision. {@code MATCHED} signifie que la proposition s'est averee designer un lieu
 * deja connu, {@code REJECTED} que l'evenement garde son adresse sans lieu rattache.</p>
 */
public enum ProposedPlaceStatus {
    PENDING,
    MATCHED,
    VALIDATED,
    REJECTED
}
