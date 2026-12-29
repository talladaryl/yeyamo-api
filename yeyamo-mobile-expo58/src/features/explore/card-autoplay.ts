/**
 * Quand la galerie d'une CARTE avance toute seule, et quand elle s'arrête (F1.3).
 *
 * <p><strong>Pourquoi un module à part.</strong> Toute la décision est ici, en
 * fonctions pures, et le composant ne fait que la lire. C'est ce qui rend les
 * règles vérifiables sans rendre quoi que ce soit — un minuteur qui continue de
 * tourner pour une carte sortie de l'écran ne se voit pas autrement qu'en
 * laissant l'application chauffer.</p>
 *
 * <p><strong>Ce que le défilement automatique coûte s'il n'est pas borné.</strong>
 * Une liste d'Explorer garde en mémoire plus de cartes qu'elle n'en montre. Un
 * minuteur par carte MONTÉE, et non par carte VISIBLE, ferait tourner une dizaine
 * de minuteurs et déclencherait autant de chargements d'image pour des cartes que
 * personne ne regarde — sur un téléphone d'entrée de gamme et un forfait compté,
 * c'est une facture et une batterie.</p>
 */

/** Le temps pendant lequel une image reste affichée dans une carte. */
export const CARD_AUTOPLAY_INTERVAL_MS = 4000;

/** La durée du fondu entre deux images d'une carte. */
export const CARD_AUTOPLAY_FADE_MS = 320;

export interface CardAutoplayConditions {
  /** Le nombre de médias de la carte. */
  total: number;
  /** La carte est dans la zone visible de la liste. */
  isVisible: boolean;
  /** L'écran qui porte la liste a le focus. */
  isFocused: boolean;
  /** L'application est au premier plan. */
  appActive: boolean;
  /** La liste est en train de défiler sous le doigt. */
  isScrolling: boolean;
  /** Un appui long est en cours sur cette carte. */
  longPressing: boolean;
  /** « Réduire les animations » est actif sur le téléphone. */
  reduceMotion: boolean;
}

/**
 * Si cette carte doit faire avancer ses images.
 *
 * <p>Toutes les conditions sont des ET : il suffit d'une seule pour arrêter. Un
 * seul média ne défile jamais — il n'y a rien vers quoi avancer, et une pastille
 * « 1/1 » n'apprendrait rien.</p>
 *
 * <p>`reduceMotion` est traité comme les autres et non à part : quand la personne
 * a demandé moins d'animations, la carte montre sa couverture, point.</p>
 */
export function shouldAutoplay({
  total,
  isVisible,
  isFocused,
  appActive,
  isScrolling,
  longPressing,
  reduceMotion,
}: CardAutoplayConditions): boolean {
  if (total <= 1) return false;
  if (reduceMotion) return false;
  if (!isVisible) return false;
  if (!isFocused) return false;
  if (!appActive) return false;
  if (isScrolling) return false;
  if (longPressing) return false;
  return true;
}

/**
 * La page suivante, en boucle.
 *
 * <p>Bornée des deux côtés : un index hors liste — ce qu'une carte recyclée peut
 * porter un instant — repart de zéro au lieu de rendre une page vide.</p>
 */
export function nextCardIndex(index: number, total: number): number {
  if (total <= 0) return 0;
  if (!Number.isInteger(index) || index < 0 || index >= total) return 0;
  return (index + 1) % total;
}

/**
 * La pastille d'une carte : « 2/5 », ou rien pour un média unique.
 *
 * <p>Avec « réduire les animations », la carte reste sur sa couverture et la
 * pastille annonce « 1/N » : elle dit qu'il y a d'autres images à voir sur la
 * page de détail, sans rien faire bouger.</p>
 */
export function cardCounterLabel(index: number, total: number): string | null {
  if (total <= 1) return null;
  const page = Math.min(Math.max(index, 0), total - 1);
  return `${page + 1}/${total}`;
}

/**
 * Les médias à PRÉCHARGER, et eux seuls.
 *
 * <p>Uniquement la page suivante, et en vignette : précharger toute la galerie en
 * pleine résolution pour chaque carte visible reviendrait à télécharger une
 * dizaine d'images par écran. La page courante n'y est pas — elle est déjà
 * affichée, donc déjà demandée.</p>
 */
export function cardPrefetchIndexes(index: number, total: number): number[] {
  if (total <= 1) return [];
  return [nextCardIndex(index, total)];
}
