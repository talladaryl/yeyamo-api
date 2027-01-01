import { useEffect, useRef, useState } from 'react';

/**
 * Quand le bouton flottant d'Explorer se montre, et quand il s'efface (T2b.1).
 *
 * <p><strong>Le défaut.</strong> Le bouton couvrait le lien « Voir tout » de la
 * section placée à sa hauteur : les deux se disputaient le coin bas-droit. Le
 * supprimer n'était pas une option -- il ouvre les deux actions PROPRES à
 * Explorer, dont le seul accès d'un explorateur à la suggestion de lieu.</p>
 *
 * <p><strong>La règle.</strong> Il s'efface quand on descend, il revient quand
 * on remonte ou quand le défilement s'arrête, et il est TOUJOURS visible en haut
 * de l'écran -- c'est là qu'on arrive, et c'est là qu'on doit le trouver sans
 * avoir rien à faire.</p>
 *
 * <p><strong>Pourquoi une fonction pure.</strong> La décision ne dépend que de
 * quatre nombres. Écrite ainsi, le harnais la conduit avec une suite de
 * positions et vérifie la règle sans monter un écran -- ce qu'aucun test de ce
 * dépôt ne sait faire.</p>
 */

/**
 * Le seuil de geste, en points.
 *
 * <p>En dessous, on ne décide rien : un défilement est bruité, et une poignée de
 * points de tremblement ferait clignoter le bouton. Vingt-quatre points, c'est
 * environ la moitié de sa hauteur.</p>
 */
export const FAB_GESTE_MINIMAL = 24;

/**
 * La zone haute où le bouton reste visible quoi qu'il arrive.
 *
 * <p>Quatre-vingts points : la hauteur de l'en-tête d'Explorer. Tant qu'on y
 * est, on vient d'arriver sur l'écran, et le bouton doit être là.</p>
 */
export const FAB_ZONE_HAUTE = 80;

/** La distance de translation : le bouton descend hors de l'écran, sans fondu. */
export const FAB_TRANSLATION = 96;

/** La durée de l'animation, en millisecondes. Courte : elle accompagne, elle ne se regarde pas. */
export const FAB_DUREE_MS = 180;

export interface EtatDefilement {
  /** La position courante du défilement, en points. */
  scrollY: number;
  /** La position au dernier calcul. */
  precedent: number;
  /** Vrai tant que le doigt ou l'inertie font défiler. */
  isScrolling: boolean;
  /** Ce que le bouton fait en ce moment. */
  masque: boolean;
}

/**
 * Faut-il masquer le bouton ?
 *
 * <p>L'ordre des règles compte. La zone haute l'emporte sur tout : même en
 * descendant, on ne masque pas un bouton que la personne vient de voir
 * apparaître. Puis l'arrêt du défilement le ramène. Puis la direction décide,
 * si le geste dépasse le seuil. Sinon, rien ne change -- c'est ce qui évite le
 * clignotement.</p>
 */
export function faudraitMasquer({ scrollY, precedent, isScrolling, masque }: EtatDefilement): boolean {
  if (scrollY <= FAB_ZONE_HAUTE) return false;
  if (!isScrolling) return false;
  const delta = scrollY - precedent;
  if (delta > FAB_GESTE_MINIMAL) return true;
  if (delta < -FAB_GESTE_MINIMAL) return false;
  return masque;
}

/**
 * Le même calcul, branché sur l'état de défilement de l'écran.
 *
 * <p>La position précédente est gardée dans une référence, et elle n'est mise à
 * jour que lorsque le geste a dépassé le seuil : sinon un défilement lent, point
 * par point, ne franchirait jamais le seuil et le bouton ne bougerait pas.</p>
 */
export function useFabMasque(scrollY: number, isScrolling: boolean): boolean {
  const precedent = useRef(scrollY);
  const [masque, setMasque] = useState(false);

  useEffect(() => {
    // Le relâchement précède parfois l'inertie de quelques millisecondes.
    // Une pause, même doigt posé, doit aussi rendre le bouton accessible.
    if (scrollY <= FAB_ZONE_HAUTE) {
      precedent.current = scrollY;
      setMasque(false);
      return;
    }
    const prochain = isScrolling
      ? faudraitMasquer({ scrollY, precedent: precedent.current, isScrolling, masque })
      : masque;
    if (!isScrolling || (prochain ? scrollY > precedent.current : scrollY < precedent.current)) {
      precedent.current = scrollY;
    }
    if (prochain !== masque) setMasque(prochain);
    if (!prochain) return;
    const timer = setTimeout(() => {
      precedent.current = scrollY;
      setMasque(false);
    }, isScrolling ? 180 : 60);
    return () => clearTimeout(timer);
  }, [isScrolling, masque, scrollY]);

  return masque;
}
