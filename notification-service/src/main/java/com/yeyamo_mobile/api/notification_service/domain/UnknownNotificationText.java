package com.yeyamo_mobile.api.notification_service.domain;

/**
 * Ce qu'on affiche quand on ne sait pas quoi afficher (AP 3.1).
 *
 * <p><strong>Le defaut.</strong> {@code EventNotificationPolicy.variables} posait
 * {@code message = notificationType}, et le modele de repli {@code default} a
 * pour corps <code>{{message}}</code>. Tout type sans modele affichait donc son
 * CODE a l'ecran : {@code BOOKING_CONFIRMED}, {@code EVENT_REGISTRATION_RECEIVED}
 * et dix-sept autres. V16 donne un modele aux dix-neuf, mais le repli reste la
 * pour le type que personne n'a encore ecrit -- et il ne doit plus jamais rendre
 * un code.</p>
 *
 * <p>Le texte est le MEME que celui du mobile
 * ({@code src/features/notifications/notification-text.ts}), volontairement : une
 * notification inconnue dit la meme chose, qu'elle vienne du serveur ou qu'elle
 * soit rattrapee a l'affichage.</p>
 */
public final class UnknownNotificationText {

    private static final String FRENCH = "Nouvelle activité";
    private static final String ENGLISH = "New activity";

    private UnknownNotificationText() {
    }

    /**
     * Le repli dans la langue de la personne.
     *
     * <p>Toute langue autre que l'anglais retombe sur le francais, parce que
     * c'est la langue par defaut de {@code NotificationPreference} et celle de la
     * quasi-totalite des modeles.</p>
     */
    public static String of(String locale) {
        return locale != null && locale.toLowerCase().startsWith("en") ? ENGLISH : FRENCH;
    }
}
