/**
 * Où va-t-on quand on touche une proposition de planning (F5.1).
 *
 * <p><strong>Le constat.</strong> Une proposition n'était pas touchable : la
 * carte était un `View` sans action. Et elle ne pouvait pas l'être simplement —
 * l'identifiant à employer n'est pas le même selon le type. Pour un LIEU,
 * `targetId` est l'identifiant de l'actif de catalogue, et la fiche d'un lieu
 * attend l'identifiant EXTERNE, celui que le serveur transporte désormais dans
 * `detailId`.</p>
 *
 * <p>La fonction est pure pour que le harnais l'exécute : c'est le genre de
 * correspondance qu'on ne vérifie pas à l'œil.</p>
 */

import type { AdventureRecommendation, AdventureTargetType } from './adventure.types';

/** Le dossier de route, par type de cible. */
const ROUTES: Record<AdventureTargetType, string | null> = {
  PLACE: '(places)',
  EVENT: '(events)',
  ACTIVITY: '(offers)',
  /*
   * Un contenu culturel n'a pas de fiche a lui : il est presente dans la section
   * Culture, qui ne prend pas d'identifiant. Rendre `null` laisse la carte NON
   * touchable, ce qui est honnete -- un appui sans effet est pire.
   */
  CULTURE_CONTENT: null,
};

/**
 * L'adresse de la fiche, ou `null` quand il n'y en a pas.
 *
 * <p>L'identifiant vient de `detailId` quand le serveur le donne, sinon de
 * `targetId` : une proposition enregistrée avant F5.1 reste ouvrable si son type
 * emploie le même identifiant des deux côtés, et c'est le cas d'un événement.</p>
 */
export function adventureTargetHref(
    recommendation: Pick<AdventureRecommendation, 'targetType' | 'targetId' | 'detailId'>,
): string | null {
  const folder = ROUTES[recommendation.targetType] ?? null;
  if (!folder) return null;
  const id = (recommendation.detailId ?? recommendation.targetId ?? '').trim();
  if (!id) return null;
  return `/${folder}/${encodeURIComponent(id)}`;
}
