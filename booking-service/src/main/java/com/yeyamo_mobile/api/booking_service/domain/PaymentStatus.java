package com.yeyamo_mobile.api.booking_service.domain;

/**
 * L'état du paiement d'une réservation.
 *
 * <p>{@code REFUND_REQUESTED} est l'ajout de P5 : une annulation faite
 * <strong>dans le délai</strong> doit être remboursée intégralement, et ce
 * remboursement est <strong>manuel</strong> en V1. Cet état le dit, et il est
 * filtrable — c'est par lui que la console administrateur trouve ce qu'il reste à
 * rembourser.</p>
 *
 * <p>Il se distingue de {@code REFUND_PENDING}, qui signifie « une commande de
 * remboursement a été envoyée au fournisseur de paiement », et de
 * {@code REFUND_NOT_REQUESTED}, qui signifie « rien n'est dû ».</p>
 */
public enum PaymentStatus {
    AUTHORIZATION_PENDING,
    AUTHORIZED,
    FAILED,
    REFUND_PENDING,
    REFUNDED,
    REFUND_NOT_REQUESTED,
    NOT_REQUIRED,
    /** Remboursement intégral dû, à faire à la main par un administrateur. */
    REFUND_REQUESTED
}
