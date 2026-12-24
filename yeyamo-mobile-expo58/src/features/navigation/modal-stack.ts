import { router, type Href } from 'expo-router';

/**
 * Ouvrir une fiche depuis une modale, sans la laisser derriere (H1.4).
 *
 * <p><strong>Le defaut.</strong> La pile native d'Expo Router presente une
 * modale PAR-DESSUS la pile ; empiler ensuite un ecran declare
 * {@code presentation: 'card'} l'ajoute SOUS la modale, qui reste donc
 * affichee. En production, une notification d'evenement -- le rappel J-2 livre
 * en T2-C, une inscription, une annulation -- ouvrait ainsi
 * {@code (events)/[id]} derriere la modale d'une publication : l'ecran etait
 * charge, invisible, et le bouton « retour » de la modale ramenait au fil en
 * donnant l'impression que la notification n'avait rien ouvert.</p>
 *
 * <p><strong>Le correctif.</strong> Fermer la modale AVANT d'empiler la fiche.
 * Aucune option d'en-tete n'est touchee et aucune route n'est redeclaree : la
 * correction est dans la navigation, pas dans la presentation, ce qui evite le
 * remontage d'ecran corrige en T2-A 3.1.</p>
 *
 * <p><strong>Le retour.</strong> Depuis la fiche, « retour » ramene a l'ecran
 * qui etait sous la modale -- le fil, la liste des stories. C'est le
 * comportement attendu : on a demande a aller ailleurs, pas a revenir a une
 * publication qu'on avait quittee.</p>
 */

/**
 * Les routes presentees en modale, telles que {@code src/app/_layout.tsx} les
 * declare.
 *
 * <p>Chaque entree est la suite de segments de la route, groupes compris :
 * {@code useSegments()} les conserve, contrairement a {@code usePathname()} qui
 * les omet -- {@code /(post)/42} y vaut {@code /42}, ce qui ne permet pas de
 * reconnaitre une modale.</p>
 *
 * <p>Toute nouvelle route declaree {@code presentation: 'modal'},
 * {@code 'fullScreenModal'} ou {@code 'transparentModal'} doit etre ajoutee
 * ici ; le harnais le verifie en lisant le vrai {@code _layout.tsx}.</p>
 */
export const MODAL_ROUTES: readonly string[][] = [
  ['(post)', '[id]'],
  ['(post)', '[id]', 'comments'],
  ['(story)', '[id]'],
];

/** Les segments de la route affichee, publies par la disposition racine. */
let knownSegments: readonly string[] = [];

/**
 * Enregistre la route affichee.
 *
 * <p>Appelee par {@code RootNavigator}, qui lit deja {@code useSegments()}.
 * Elle existe parce que la navigation declenchee par une notification se fait
 * hors de React : {@code handleNotificationNavigation} n'a pas de crochet a sa
 * disposition.</p>
 */
export function rememberCurrentSegments(segments: readonly string[]): void {
  knownSegments = segments;
}

/** Les segments de la route affichee, tels que la disposition racine les voit. */
export function currentSegments(): readonly string[] {
  return knownSegments;
}

/** Si cette suite de segments designe une route presentee en modale. */
export function isModalRoute(segments: readonly string[]): boolean {
  return MODAL_ROUTES.some(
    (modal) => modal.length === segments.length && modal.every((part, index) => part === segments[index]),
  );
}

/**
 * Ouvre une fiche, en fermant d'abord la modale si l'on vient d'une modale.
 *
 * @param href la fiche a ouvrir
 * @param segments les segments de la route affichee ; par defaut ceux que la
 *   disposition racine a publies
 */
export function openDetail(href: Href, segments: readonly string[] = currentSegments()): void {
  if (isModalRoute(segments) && router.canDismiss()) {
    router.dismiss();
  }
  router.push(href);
}
