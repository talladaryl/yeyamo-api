import type { FeeSchedule } from '@/features/partner-events/partner-events.types';

/**
 * Ce que le partenaire reçoit pour un billet.
 *
 * <p>L'acheteur paie **exactement** le prix affiché : aucun supplément ne lui est
 * ajouté (`buyerSurchargeRate` vaut zéro et le dit). La commission de YeYamo (3 %) et
 * les frais de l'agrégateur de paiement (1,5 %) sont **déduits de la part du
 * partenaire**.</p>
 *
 * <p>Arrondi vers le bas : annoncer un franc de plus que ce qui sera versé serait une
 * promesse fausse. Un billet gratuit ne rapporte rien et ne coûte rien.</p>
 */
export function partnerShare(price: number, fees: FeeSchedule): number {
  if (!Number.isFinite(price) || price <= 0) return 0;
  return Math.floor(price * (1 - fees.totalDeductedRate));
}

/** Le barème que le serveur applique, au cas où `GET /tickets/fees` ne réponde pas. */
export const DEFAULT_FEE_SCHEDULE: FeeSchedule = {
  platformRate: 0.03,
  providerRate: 0.015,
  totalDeductedRate: 0.045,
  minimumPaidPrice: 100,
  buyerSurchargeRate: 0,
  currency: 'XAF',
  // CP 4.1. Le repli ne vend rien : si `GET /tickets/fees` ne repond pas, l'ecran
  // propose un billet gratuit plutot que d'ouvrir une saisie de prix que le
  // serveur refuserait.
  paidTicketsEnabled: false,
};

/**
 * Les repères du barème, vérifiés au chargement du module en développement.
 *
 * <p>Ce dépôt n'a ni Jest, ni `tsx`, ni `ts-node`, et P4cd n'autorise aucune
 * dépendance nouvelle : ce contrôle remplace le test unitaire. Il n'est pas un
 * contrôle de type — une multiplication ne s'exprime pas dans le système de types —
 * mais une vérification réelle du calcul, qui parle dans la console dès le premier
 * écran de billetterie si le barème dérive.</p>
 */
export const FEE_CHECKPOINTS: readonly (readonly [price: number, share: number])[] = [
  [100, 95],
  [2500, 2387],
  [5000, 4775],
  [0, 0],
];

if (__DEV__) {
  for (const [price, expected] of FEE_CHECKPOINTS) {
    const actual = partnerShare(price, DEFAULT_FEE_SCHEDULE);
    if (actual !== expected) {
      console.warn(`[fees] partnerShare(${price}) vaut ${actual}, attendu ${expected}`);
    }
  }
}
