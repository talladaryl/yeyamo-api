/**
 * Quelle section d'Explorer est réellement sous les yeux (F1.3).
 *
 * <p><strong>Pourquoi pas `onViewableItemsChanged`.</strong> Le cahier demande ce
 * rappel « ou équivalent ». Il appartient à `FlatList`, et l'écran d'Explorer
 * n'en contient aucune : c'est un `ScrollView` vertical qui empile des sections,
 * chacune étant un `ScrollView` horizontal de cartes construites par `map`.
 * Convertir tout l'écran en listes virtualisées serait un remaniement profond, à
 * la veille d'un build de production, pour un écran que Daryl vient de recetter.</p>
 *
 * <p><strong>L'équivalent retenu, et pourquoi il suffit.</strong> La visibilité
 * est calculée par SECTION, à partir du défilement vertical. C'est la bonne unité
 * ici : les cartes d'une section sont alignées sur une seule ligne horizontale,
 * donc elles entrent et sortent de l'écran ensemble, verticalement. Une carte
 * poussée hors de l'écran sur la DROITE reste à moins d'une largeur d'écran du
 * doigt, et son minuteur s'arrête de toute façon dès que la liste défile.</p>
 *
 * <p>Fonction pure : elle se vérifie sans rendu, et c'est elle qui décide — le
 * composant ne fait que la lire.</p>
 */

/**
 * La marge, en points, ajoutée de part et d'autre de l'écran.
 *
 * <p>Une section qui affleure le bord compte comme visible : la personne la voit
 * déjà, et attendre qu'elle soit entièrement entrée ferait démarrer le
 * défilement trop tard. Au-delà, le minuteur tourne pour rien.</p>
 */
export const VISIBILITY_MARGIN = 80;

export interface SectionBox {
  /** Position du haut de la section dans le contenu défilant. */
  top: number;
  /** Hauteur de la section. */
  height: number;
}

/**
 * Si cette section croise la fenêtre visible.
 *
 * <p>Une hauteur inconnue ou nulle rend `false` : c'est l'état d'avant la
 * première mesure, et faire tourner un minuteur pour une section dont on ne sait
 * pas où elle est serait exactement ce que cette règle évite.</p>
 */
export function isSectionVisible({
  section,
  scrollY,
  viewportHeight,
}: {
  section: SectionBox | null | undefined;
  scrollY: number;
  viewportHeight: number;
}): boolean {
  if (!section) return false;
  if (!Number.isFinite(section.height) || section.height <= 0) return false;
  if (!Number.isFinite(viewportHeight) || viewportHeight <= 0) return false;

  const offset = Number.isFinite(scrollY) ? scrollY : 0;
  const windowTop = offset - VISIBILITY_MARGIN;
  const windowBottom = offset + viewportHeight + VISIBILITY_MARGIN;
  const sectionBottom = section.top + section.height;

  return sectionBottom > windowTop && section.top < windowBottom;
}
