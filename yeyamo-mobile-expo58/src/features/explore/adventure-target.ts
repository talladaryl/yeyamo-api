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
 *
 * <p><strong>Aucun repli hasardeux (F5 b).</strong> Pour un lieu, `targetId` est
 * l'identifiant du catalogue : s'en servir ouvrirait une mauvaise fiche. Mieux
 * vaut une carte qu'on ne peut pas ouvrir qu'une carte qui ouvre autre chose.</p>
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
 * Les types dont `targetId` ouvre la BONNE fiche, à défaut de `detailId`.
 *
 * <p><strong>Un LIEU n'en fait pas partie, et c'est le point (F5 b).</strong>
 * Son `targetId` est l'identifiant de l'ACTIF DE CATALOGUE. Retomber dessus
 * n'ouvrirait pas une fiche vide : cela ouvrirait une MAUVAISE fiche, ou un 404
 * — « Hôtel Mont Fébé » porte `0e6838f8` au catalogue et `30603b89` chez
 * place-service. Un lieu sans identifiant de fiche reste donc NON touchable,
 * jusqu'à ce que le rattrapage l'ait rempli.</p>
 *
 * <p>Un événement, lui, est émis avec le même identifiant des deux côtés : son
 * repli est sûr, et il garde les plannings d'avant F5.1 ouvrables.</p>
 */
const FALLBACK_ON_TARGET_ID: readonly AdventureTargetType[] = ['EVENT'];

/**
 * L'adresse de la fiche, ou `null` quand il n'y en a pas.
 *
 * <p>L'identifiant vient de `detailId` quand le serveur le donne. À défaut, le
 * repli sur `targetId` n'est consenti qu'aux types pour lesquels il désigne la
 * même chose — voir {@link FALLBACK_ON_TARGET_ID}.</p>
 */
export function adventureTargetHref(
    recommendation: Pick<AdventureRecommendation, 'targetType' | 'targetId' | 'detailId'>,
): string | null {
  const folder = ROUTES[recommendation.targetType] ?? null;
  if (!folder) return null;
  const detailId = (recommendation.detailId ?? '').trim();
  const fallback = FALLBACK_ON_TARGET_ID.includes(recommendation.targetType)
    ? (recommendation.targetId ?? '').trim()
    : '';
  const id = detailId || fallback;
  if (!id) return null;
  return `/${folder}/${encodeURIComponent(id)}`;
}
