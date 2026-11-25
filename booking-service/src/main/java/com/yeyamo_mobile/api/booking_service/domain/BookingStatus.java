package com.yeyamo_mobile.api.booking_service.domain;

/**
 * L'état d'une réservation.
 *
 * <p>Les quatre premiers existaient avant P5 et gardent exactement leur sens. Les trois
 * suivants nomment ce qu'on ne savait pas dire : qui s'est présenté, qui ne s'est pas
 * présenté, et qui a annulé trop tard — trois issues que le partenaire traite
 * différemment, et que P6 comptera différemment.</p>
 */
public enum BookingStatus {
    PENDING,
    CONFIRMED,
    CANCELLED,
    COMPLETED,
    /** Contrôlé à l'entrée : le QR a été scanné, ou la présence marquée à la main. */
    CHECKED_IN,
    /** Absent au-delà de la tolérance de retard : le montant payé reste acquis. */
    NO_SHOW,
    /** Annulé hors délai : la place est rendue, l'acompte reste acquis au partenaire. */
    CANCELLED_LATE
}
