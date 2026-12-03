/**
 * Les fonctionnalites que la V1 n'ouvre pas encore.
 *
 * <p>Chaque indicateur masque **l'entree** d'un ecran qui existe mais qui ne
 * rend pas encore ce qu'il promet : liste vide hors mode demonstration,
 * donnees figees, ou bouton sans action. L'ecran n'est pas supprime — il
 * reprend sa place en passant son indicateur a `true`, sans autre
 * modification.</p>
 *
 * <p>**Faux par defaut**, volontairement : un ecran oublie reste cache plutot
 * que de s'ouvrir sur une maquette. C'est l'inverse de
 * `src/config/featureFlags.ts`, qui gouverne des fonctionnalites deja
 * raccordees et vaut `true` par defaut. Les deux coexistent sans se
 * recouvrir.</p>
 *
 * <p>Dans un fichier commite, seuls des **noms** de variables apparaissent :
 * les valeurs viennent de l'environnement.</p>
 */

/** Faux sauf si la variable vaut explicitement `true`. */
const enabled = (value: string | undefined): boolean => value?.toLowerCase() === 'true';

/**
 * Le guide de premiere utilisation du fil (C2 G1).
 *
 * <p>Une constante, et non une variable d'environnement comme les indicateurs
 * `V1_FEATURES` ci-dessous : le guide est raccorde et doit s'afficher au test
 * ferme. A `false`, il ne s'affiche jamais et rien d'autre ne change -- ni
 * mesure, ni ecriture de cle, ni trace.</p>
 */
export const COACHMARKS_ENABLED = true;

export interface V1Features {
  /** `(partner-dashboard)/reservations` : `mockData.reservations`, liste vide hors demonstration. */
  partnerReservations: boolean;
  /** `(partner-dashboard)/reviews` : avis figes, et la reponse n'est ecrite que dans l'etat React. */
  partnerReviews: boolean;
  /** `(partner-dashboard)/event/[id]/ticket-orders` : ecran d'etat statique, aucun appel. */
  partnerTicketOrders: boolean;
  /** `(partner-dashboard)/event/[id]/analytics` : ecran d'etat statique, aucun appel. */
  partnerEventAnalytics: boolean;
  /** `(auth)/register-partner-multistep` : ne fait qu'une redirection vers `register-partner`. */
  partnerMultistepRegistration: boolean;
}

export const V1_FEATURES: V1Features = {
  partnerReservations: enabled(process.env.EXPO_PUBLIC_FEATURE_PARTNER_RESERVATIONS),
  partnerReviews: enabled(process.env.EXPO_PUBLIC_FEATURE_PARTNER_REVIEWS),
  partnerTicketOrders: enabled(process.env.EXPO_PUBLIC_FEATURE_PARTNER_TICKET_ORDERS),
  partnerEventAnalytics: enabled(process.env.EXPO_PUBLIC_FEATURE_PARTNER_EVENT_ANALYTICS),
  partnerMultistepRegistration: enabled(process.env.EXPO_PUBLIC_FEATURE_PARTNER_MULTISTEP_REGISTRATION),
};

export function useV1Features(): V1Features {
  return V1_FEATURES;
}

export default V1_FEATURES;
