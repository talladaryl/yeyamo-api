import { OFFER_LIMITS } from './offers.types';

/**
 * L'acompte d'une table, tel que le serveur le calcule.
 *
 * <p>`plafond(prix moyen × couverts × taux / 100)`, **arrondi vers le haut**, et porté
 * à 100 FCFA s'il est positif et inférieur. Arrondir vers le bas ferait payer la
 * différence au partenaire ; un acompte de 30 FCFA ne serait pas encaissable par
 * l'agrégateur.</p>
 *
 * <p>Cette fonction sert l'**aperçu** affiché au partenaire comme à l'acheteur — d'où
 * sa place dans `features/offers`, que les deux côtés lisent. Le montant
 * qui sera réellement prélevé est toujours celui que le serveur renvoie :
 * `BookableOfferEntity.amountFor`.</p>
 */
export function depositAmount(unitPrice: number, partySize: number, depositRate: number): number {
  if (!Number.isFinite(unitPrice) || unitPrice <= 0 || partySize < 1) return 0;
  const raw = Math.ceil((unitPrice * partySize * depositRate) / 100);
  return Math.max(raw, OFFER_LIMITS.minimumPaidPrice);
}

/** Le montant dû pour un groupe, selon le type d'offre. */
export function amountDue(
  kind: 'ACTIVITY' | 'TABLE',
  unitPrice: number,
  partySize: number,
  depositRate: number | null,
): number {
  if (!Number.isFinite(unitPrice) || unitPrice <= 0 || partySize < 1) return 0;
  if (kind === 'TABLE' && depositRate != null) {
    return depositAmount(unitPrice, partySize, depositRate);
  }
  return unitPrice * partySize;
}

/**
 * Les repères du calcul, vérifiés au chargement du module en développement.
 *
 * <p>Ce dépôt n'a ni Jest, ni `tsx`, ni `ts-node`, et P5 n'autorise aucune dépendance
 * nouvelle : ce contrôle remplace le test unitaire. Les trois premiers viennent du
 * cahier des charges, le quatrième de l'arrondi vers le haut.</p>
 */
export const DEPOSIT_CHECKPOINTS: readonly (readonly [price: number, party: number, rate: number, deposit: number])[] = [
  [7500, 2, 20, 3000],
  [300, 1, 10, 100],
  [0, 4, 20, 0],
  [3333, 1, 15, 500],
];

if (__DEV__) {
  for (const [price, party, rate, expected] of DEPOSIT_CHECKPOINTS) {
    const actual = depositAmount(price, party, rate);
    if (actual !== expected) {
      console.warn(`[deposit] depositAmount(${price}, ${party}, ${rate}) vaut ${actual}, attendu ${expected}`);
    }
  }
}
