package com.yeyamo_mobile.api.booking_service.domain;

import java.time.Duration;

/**
 * Jusqu'à quand une réservation payée peut être annulée sans perte.
 *
 * <p>Le partenaire choisit parmi ces quatre valeurs, et pas une durée libre : une
 * liste fermée se dit en une phrase à l'acheteur (« annulation gratuite jusqu'à
 * 2 heures avant ») et se vérifie sans ambiguïté.</p>
 */
public enum CancellationWindow {
    MINUTES_30(Duration.ofMinutes(30)),
    HOURS_2(Duration.ofHours(2)),
    HOURS_24(Duration.ofHours(24)),
    HOURS_48(Duration.ofHours(48));

    private final Duration duration;

    CancellationWindow(Duration duration) {
        this.duration = duration;
    }

    public Duration duration() {
        return duration;
    }

    /** Le défaut du type d'offre : 48 h pour une activité, 2 h pour une table. */
    public static CancellationWindow defaultFor(OfferKind kind) {
        return kind == OfferKind.TABLE ? HOURS_2 : HOURS_48;
    }
}
