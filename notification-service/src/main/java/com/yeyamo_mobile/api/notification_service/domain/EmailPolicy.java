package com.yeyamo_mobile.api.notification_service.domain;

import java.util.Set;

/**
 * Qui a le droit de partir par courriel, et quand (AP 3.2).
 *
 * <p><strong>Ce que faisait le code.</strong>
 * {@code NotificationApplicationService.create} bouclait sur
 * {@code NotificationChannel.values()} et creait une livraison pour TOUT canal
 * active dans les preferences. Une personne qui avait coche « E-mails » recevait
 * donc un courriel pour chaque mention J'aime, chaque reponse, chaque abonnement,
 * chaque message. C'est la definition d'une boite a spam, et le meilleur moyen de
 * finir en indesirable -- ce qui ferait tomber avec nous le seul courriel qui
 * compte vraiment : le code a usage unique.</p>
 *
 * <p><strong>La regle.</strong> Un courriel IMMEDIAT seulement pour :</p>
 * <ul>
 *   <li>le code a usage unique -- envoye par auth-service, qui ne passe pas par
 *       ici : {@code EmailService.sendEmailVerificationOtp},
 *       {@code sendPasswordResetOtp}, {@code sendAccountDeletionCode} ;</li>
 *   <li>la securite du compte -- {@code user.password_changed} ;</li>
 *   <li>la confirmation d'une reservation -- {@code BOOKING_CONFIRMED} ;</li>
 *   <li>la confirmation d'un billet -- {@code TICKET_CONFIRMED}, inscrit ici
 *       d'avance : ticket-service publie {@code ticket.issued}, mais
 *       {@code EventNotificationPolicy.notificationType} ne le traduit en aucun
 *       type, donc aucune notification n'en nait aujourd'hui. Le jour ou ce
 *       chainon sera pose, le courriel sera deja autorise.</li>
 * </ul>
 *
 * <p>Tout le reste part dans l'application et en notification poussee, jamais par
 * courriel immediat.</p>
 *
 * <p><strong>Les deux entrees qui demandent une explication.</strong></p>
 * <ul>
 *   <li>{@code REENGAGEMENT_DIGEST} n'est pas un courriel immediat : c'est le
 *       resume hebdomadaire, la seule exception que 3.2 autorise. Il traverse la
 *       meme porte, donc il doit figurer ici -- mais
 *       {@link #allowsImmediateEmail(String)} le refuse, et c'est ce que verifie
 *       {@code EmailSentOnlyForAllowedTypesTest}.</li>
 *   <li>{@code EVENT_STAFF_INVITATION_PENDING} s'adresse a quelqu'un qui n'a PAS
 *       de compte : son destinataire est l'identifiant de l'invitation, et le
 *       courriel est le seul moyen de l'atteindre (T2-D 5.1,
 *       {@code EventNotificationPolicy.recipientFor}). Le refuser ne rendrait pas
 *       la politique plus stricte, cela casserait une fonction livree. C'est un
 *       choix explicite, a retirer en supprimant UNE ligne si Daryl prefere s'en
 *       tenir a la lettre de 3.2.</li>
 * </ul>
 */
public final class EmailPolicy {

    /** Le resume hebdomadaire : autorise, mais jamais immediat. */
    public static final String WEEKLY_DIGEST = "REENGAGEMENT_DIGEST";

    private static final Set<String> IMMEDIATE = Set.of(
            "user.password_changed",
            "BOOKING_CONFIRMED",
            "TICKET_CONFIRMED",
            "EVENT_STAFF_INVITATION_PENDING");

    private EmailPolicy() {
    }

    /**
     * Ce type peut-il partir par courriel a l'instant ou il nait ?
     *
     * <p>La comparaison est exacte : pas de prefixe, pas de {@code startsWith}.
     * Un type voisin qu'on ajouterait demain -- {@code BOOKING_CONFIRMED_LATE} par
     * exemple -- n'herite de rien.</p>
     */
    public static boolean allowsImmediateEmail(String notificationType) {
        return notificationType != null && IMMEDIATE.contains(notificationType);
    }

    /**
     * Ce type peut-il donner lieu a une livraison par courriel, immediate ou non ?
     *
     * <p>C'est la porte posee dans {@code NotificationApplicationService} : elle
     * laisse passer les types immediats ET le resume hebdomadaire, rien d'autre.</p>
     */
    public static boolean allowsEmail(String notificationType) {
        return allowsImmediateEmail(notificationType) || WEEKLY_DIGEST.equals(notificationType);
    }
}
