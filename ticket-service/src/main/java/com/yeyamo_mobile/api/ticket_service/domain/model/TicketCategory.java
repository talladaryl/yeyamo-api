package com.yeyamo_mobile.api.ticket_service.domain.model;

import java.util.Locale;

/**
 * Les cinq categories de billets, du niveau d'entree au plus eleve (T2-C 4.1).
 *
 * <p><strong>Le defaut corrige.</strong> {@code ticket_types} n'avait aucune
 * colonne de categorie : {@code code} et {@code name} etaient libres, et la
 * production en contient un seul exemplaire, {@code CONCERT_TIAKOLA}. Rien ne
 * garantissait donc qu'un evenement n'ait pas deux fois la meme categorie, ni
 * que l'application puisse afficher une etiquette coherente -- elle n'avait que
 * du texte libre a montrer.</p>
 *
 * <p>L'ordre de declaration EST l'ordre d'affichage : {@link #ordinal()} sert de
 * rang, du niveau d'entree au plus eleve. Les libelles francais restent cote
 * application -- le serveur rend le code, l'application l'ecrit.</p>
 */
public enum TicketCategory {
    /** Niveau d'entree. C'est aussi la valeur de repli d'un code libre. */
    STANDARD,
    CLASSIQUE,
    PREMIUM,
    VIP,
    VVIP;

    /**
     * La categorie d'un code libre ; {@link #STANDARD} quand il n'en designe aucune.
     *
     * <p>C'est exactement la regle de la migration {@code V7} : un type existant
     * dont le code ne nomme pas une categorie recoit {@code STANDARD}. Les deux
     * doivent dire la meme chose, sinon un type migre et un type relu
     * differeraient.</p>
     */
    public static TicketCategory resolve(String code) {
        if (code == null || code.isBlank()) return STANDARD;
        try {
            return valueOf(code.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return STANDARD;
        }
    }
}
