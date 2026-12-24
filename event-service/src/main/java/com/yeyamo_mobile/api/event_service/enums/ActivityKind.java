package com.yeyamo_mobile.api.event_service.enums;

/**
 * Ce qu'une activite EST : une sortie, ou un evenement (T2-C 2.3).
 *
 * <p><strong>Le defaut corrige.</strong> La table {@code events} ne portait
 * aucune colonne de type. Une sortie sociale et un evenement billetterie y
 * vivaient melanges, distingues seulement par {@code organizer_type}, et chaque
 * lecture devait rededuire la regle pour son compte. C'est ce qui a produit C4 :
 * {@code OutingGroupConsumer} ne regardait que la visibilite, donc un evenement
 * de partenaire publie en public a recu un groupe de sortie.</p>
 *
 * <p>La frontiere est desormais ecrite une seule fois, ici, et persistee dans
 * {@code events.activity_kind} par la migration
 * {@code V17__classify_outings_and_events.sql}.</p>
 */
public enum ActivityKind {
    /**
     * Activite sociale : un groupe de discussion nait avec elle, on y
     * « Participe », le participant est membre du groupe. Aucune billetterie.
     * Creee par tout utilisateur autorise.
     */
    OUTING,
    /**
     * Billetterie : des types de billets par categorie, des quantites, un billet
     * avec QR, une equipe de controle a l'entree. On y « Obtient un billet » ou
     * on « Reserve ». Cree par un partenaire APPROUVE.
     */
    EVENT;

    /**
     * La regle de classement, unique et explicite.
     *
     * <p>Un organisateur partenaire fait un evenement ; tout le reste est une
     * sortie. {@code organizer_type} est pose a la creation et n'est jamais
     * modifie ensuite : c'est une base sure. Un organisateur inconnu -- il n'y en
     * a aucun en production -- devient une SORTIE, le modele le plus restrictif
     * des deux : ni billetterie, ni equipe de controle, ni droit de scan.</p>
     */
    public static ActivityKind of(OrganizerType organizerType) {
        return organizerType == OrganizerType.PARTNER ? EVENT : OUTING;
    }

    /** Vrai pour une activite dont les participants partagent un groupe. */
    public boolean hasDiscussionGroup() {
        return this == OUTING;
    }

    /** Vrai pour une activite qui peut vendre ou distribuer des billets. */
    public boolean hasTicketing() {
        return this == EVENT;
    }
}
