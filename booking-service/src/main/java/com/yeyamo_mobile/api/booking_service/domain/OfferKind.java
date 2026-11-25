package com.yeyamo_mobile.api.booking_service.domain;

/**
 * Ce qu'une offre vend.
 *
 * <p><strong>À ne pas confondre avec {@link ActivityType}</strong>, qui dit d'où vient un
 * créneau ({@code ACTIVITY} libre ou {@code EXPERIENCE} du catalogue). Les deux
 * énumérations portent la valeur {@code ACTIVITY} pour deux questions différentes :
 * celle-ci répond « prix par personne ou acompte sur une table ? ».</p>
 */
public enum OfferKind {
    /** Visite, atelier, randonnée : le prix est par personne, payé en entier. */
    ACTIVITY,
    /** Restaurant, bar, hôtel : seul un acompte est payé, puis déduit de l'addition. */
    TABLE
}
