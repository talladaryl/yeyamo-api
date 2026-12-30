/**
 * F6.4 c. Le partage de structure, appliqué à ce que React Query ne couvre pas.
 *
 * <p><strong>Ce qui était déjà juste.</strong> La bibliothèque partage la
 * structure des DONNÉES du cache : après un rafraîchissement qui rapporte les
 * mêmes octets, chaque publication inchangée reste le même objet. C'est mesuré
 * par {@code FeedItemRendersAtMostTwiceTest}, qui fait tourner le vrai
 * `feedApi.getFeed` deux fois et constate une seule émission et une seule
 * identité.</p>
 *
 * <p><strong>Ce qui ne l'était pas.</strong> Tout ce que l'écran et la liste
 * DÉRIVENT de ces données était reconstruit sans condition : la liste aplatie
 * des pages, puis l'ensemble des auteurs suivis, recalculé par un effet à chaque
 * changement d'identité de cette liste. Chacune de ces reconstructions est un
 * objet neuf pour un contenu identique, donc un nouvel état, donc un rendu de la
 * liste, donc un `renderItem` neuf et un passage sur toutes les cellules. Le
 * `React.memo` des cartes encaisse ce passage tant que leurs props sont égales,
 * mais il n'a plus aucune marge : la moindre prop devenue instable fait
 * redessiner tout le fil. Le compteur du journal montait ainsi à 4 et 5.</p>
 *
 * <p>Ces deux fonctions ferment la chaîne : une valeur dérivée dont le contenu
 * n'a pas bougé rend l'objet PRÉCÉDENT, et rien en aval ne bouge.</p>
 */

/**
 * Le tableau précédent si son contenu est identique, élément par élément et par
 * référence.
 *
 * <p>La comparaison est volontairement superficielle : les éléments viennent du
 * cache, où la bibliothèque a déjà partagé leur structure. Comparer en
 * profondeur referait son travail, pour le même résultat.</p>
 */
export function sameArrayIfUnchanged<T>(previous: readonly T[] | undefined, next: T[]): T[] {
  if (!previous || previous.length !== next.length) return next;
  for (let index = 0; index < next.length; index += 1) {
    if (previous[index] !== next[index]) return next;
  }
  return previous as T[];
}

/** L'ensemble précédent si ses membres sont exactement les mêmes. */
export function sameSetIfUnchanged<T>(previous: ReadonlySet<T>, next: Set<T>): Set<T> {
  if (previous.size !== next.size) return next;
  for (const member of next) {
    if (!previous.has(member)) return next;
  }
  return previous as Set<T>;
}
