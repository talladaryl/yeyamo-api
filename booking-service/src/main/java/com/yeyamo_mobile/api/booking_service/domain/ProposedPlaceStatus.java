package com.yeyamo_mobile.api.booking_service.domain;

/**
 * L'état d'un lieu signalé depuis une offre.
 *
 * <p>L'offre reste visible quelle que soit cette valeur : seul le lieu attend une
 * décision. Mêmes valeurs que dans event-service, pour que la console et l'application
 * n'aient pas deux vocabulaires.</p>
 */
public enum ProposedPlaceStatus {
    PENDING,
    MATCHED,
    VALIDATED,
    REJECTED
}
