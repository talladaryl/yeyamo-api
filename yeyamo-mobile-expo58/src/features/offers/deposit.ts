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

/*
 * F6.4. L'auto-test a quitte l'application, comme dans `recurrence.ts` : il
 * tournait au CHARGEMENT du module et parlait par `console.warn`. Ses reperes
 * sont desormais verifies par le harnais, qui execute le vrai module.
 */
