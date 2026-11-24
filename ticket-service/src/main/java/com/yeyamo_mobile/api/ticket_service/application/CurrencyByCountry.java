package com.yeyamo_mobile.api.ticket_service.application;

import java.util.Locale;
import java.util.Set;

/**
 * La devise d'un pays, pour la billetterie.
 *
 * <p>La valeur par défaut historique de {@code ticket_sale_configurations.currency}
 * était {@code XOF}, ce qui est faux pour le Cameroun : la zone CEMAC utilise le franc
 * CFA d'Afrique centrale, {@code XAF}. Les deux ont la même valeur face à l'euro mais
 * ne sont pas la même monnaie, et l'agrégateur refuse un code qui ne correspond pas au
 * pays du payeur.</p>
 */
public final class CurrencyByCountry {
    /** Zone CEMAC — franc CFA d'Afrique centrale. */
    private static final Set<String> CENTRAL_AFRICA = Set.of("CM", "GA", "CF", "TD", "CG", "GQ");
    /** Zone UEMOA — franc CFA d'Afrique de l'Ouest. */
    private static final Set<String> WEST_AFRICA = Set.of("CI", "SN", "BJ", "BF", "ML", "NE", "TG", "GW");

    public static final String CENTRAL = "XAF";
    public static final String WEST = "XOF";

    private CurrencyByCountry() {}

    /**
     * La devise du pays, ou {@code null} quand il est inconnu — à l'appelant de
     * décider, plutôt que de deviner une monnaie.
     */
    public static String of(String countryCode) {
        if (countryCode == null || countryCode.isBlank()) {
            return null;
        }
        String code = countryCode.trim().toUpperCase(Locale.ROOT);
        if (CENTRAL_AFRICA.contains(code)) {
            return CENTRAL;
        }
        if (WEST_AFRICA.contains(code)) {
            return WEST;
        }
        return null;
    }
}
