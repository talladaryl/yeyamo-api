/**
 * Les paiements, fermes en V1 (R2 lot B).
 *
 * <p>L'agregateur HR-Skills Pay n'est pas utilisable. Les paiements reviennent en V1.1
 * avec un autre agregateur. <strong>Aucun code de paiement n'est supprime</strong> : ce
 * module decide ce que le mobile <em>montre</em>, et le serveur refuse de son cote
 * (`@RequiresPayments`, 409 `PAYMENTS_DISABLED`). Les deux barrieres sont independantes,
 * et c'est voulu : un mobile peut mentir, le serveur non.</p>
 *
 * <p>Ce fichier <strong>n'importe rien</strong> — ni `ENV`, ni React, ni le client HTTP.
 * C'est ce qui permet a son test de tourner sous `node` seul, sans Metro ni Jest, comme
 * `src/features/auth/partner-role.ts`. Le drapeau arrive donc en argument : chaque appelant
 * passe `ENV.PAYMENTS_ENABLED`.</p>
 */

/** Ce que le serveur renvoie quand une route de paiement est appelee malgre tout. */
export const PAYMENTS_DISABLED_CODE = 'PAYMENTS_DISABLED' as const;

/** Ce que le serveur renvoie quand un billet payant est commande. */
export const PAID_TICKETS_DISABLED_CODE = 'PAID_TICKETS_DISABLED' as const;

/**
 * Le montant que l'acheteur doit avancer.
 *
 * <p>Zero quand les paiements sont fermes, quel que soit le prix de l'offre. C'est le
 * miroir exact de `BookableOfferEntity.amountFor()` cote serveur : si les deux ne
 * s'accordaient pas, le mobile afficherait un acompte que le serveur refuserait.</p>
 *
 * <p>Un montant negatif ou non fini est ramene a zero : mieux vaut une reservation
 * gratuite qu'un formulaire de paiement pour `NaN` FCFA.</p>
 */
export function buyerAmountDue(amount: number, paymentsEnabled: boolean): number {
  if (!paymentsEnabled) return 0;
  if (!Number.isFinite(amount) || amount <= 0) return 0;
  return amount;
}

/**
 * Un billet payant peut-il etre commande ?
 *
 * <p>Non quand les paiements sont fermes. La billetterie reste ouverte pour les billets
 * <strong>gratuits</strong>, avec le plafond existant de 10 par compte et par evenement :
 * c'est la decision produit de la V1, pas une degradation de la billetterie.</p>
 */
export function paidTicketsAllowed(paymentsEnabled: boolean): boolean {
  return paymentsEnabled;
}

/**
 * Une commande d'oeuvre peut-elle etre creee ?
 *
 * <p>Non quand les paiements sont fermes : une commande d'oeuvre n'a <em>aucun</em>
 * parcours gratuit — elle existe pour encaisser. Contrairement a une offre, il n'y a rien
 * a proposer a la place, d'ou un ecran qui dit la raison au lieu d'un formulaire inerte.</p>
 */
export function artworkOrdersAllowed(paymentsEnabled: boolean): boolean {
  return paymentsEnabled;
}

/**
 * Les phrases affichees quand un parcours est ferme.
 *
 * <p>Elles disent <strong>ce qui est possible</strong> et non seulement ce qui ne l'est
 * pas : « reservez sans acompte » plutot que « paiement indisponible ». Un message qui ne
 * dit pas quoi faire ensuite laisse l'utilisateur bloque.</p>
 *
 * <p>Pas de date promise : « bientot » tient, « en janvier » engage.</p>
 */
export const PAYMENTS_CLOSED_NOTICE = {
  /** Offre `ACTIVITY` ou `TABLE` : la reservation marche, sans acompte. */
  offer:
    'Le paiement en ligne arrive bientot. En attendant, reservez sans acompte : vous reglez sur place.',
  /** Billetterie : les billets gratuits restent disponibles. */
  paidTicket:
    'Les billets payants arrivent bientot. Les billets gratuits de cet evenement restent disponibles.',
  /** Commande d'oeuvre : aucun parcours de remplacement. */
  artworkOrder:
    'Les commandes d’oeuvres rouvriront avec le paiement en ligne. Contactez l’artisan par la messagerie en attendant.',
  /** Espace partenaire : la page finance n'a rien a montrer. */
  partnerFinance:
    'Aucun encaissement n’a lieu tant que le paiement en ligne n’est pas ouvert.',
} as const;

export type PaymentsClosedTopic = keyof typeof PAYMENTS_CLOSED_NOTICE;

/** La phrase a afficher, ou `null` quand les paiements sont ouverts. */
export function paymentsClosedNotice(
  topic: PaymentsClosedTopic,
  paymentsEnabled: boolean,
): string | null {
  return paymentsEnabled ? null : PAYMENTS_CLOSED_NOTICE[topic];
}
