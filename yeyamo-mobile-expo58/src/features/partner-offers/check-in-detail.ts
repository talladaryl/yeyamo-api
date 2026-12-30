/**
 * La phrase que l'ecran de l'equipe affiche apres un controle (F3.2).
 *
 * <p><strong>Le constat.</strong> Un scan reussi affichait « 3 personnes », sans
 * dire combien venaient d'entrer ni combien restaient dehors. Un groupe qui
 * arrive en deux fois -- le cas normal d'une table -- ne pouvait donc pas etre
 * suivi : le portier relisait le meme « 3 personnes » au second passage.</p>
 *
 * <p>Comme pour les cartes, le texte vit ici et non dans l'ecran, pour que le
 * harnais execute le vrai code.</p>
 */

import { partySizeLabel } from '@/features/profile/reservation-card';

/** « 2 restantes », au singulier quand il n'en reste qu'une. */
function remainingLabel(remaining: number): string {
  return `${remaining} ${remaining > 1 ? 'restantes' : 'restante'}`;
}

/**
 * « 3 personnes · 1 entrée · 2 restantes ».
 *
 * @param partySize l'effectif de la reservation, tel que le serveur le rend
 * @param checkedInCount le cumul des entrees, apres ce controle
 * @param remaining combien peuvent encore entrer
 * @returns `null` quand le serveur n'a rendu aucun effectif : l'ecran n'affiche
 *     alors pas de seconde ligne, plutot qu'une phrase a trous
 */
export function checkInDetail(partySize: number | null | undefined,
    checkedInCount: number | null | undefined,
    remaining: number | null | undefined): string | null {
  if (partySize === null || partySize === undefined) return null;
  const parts = [partySizeLabel(partySize, checkedInCount)];
  const left = Number(remaining ?? 0);
  if (left > 0) parts.push(remainingLabel(left));
  return parts.join(' · ');
}

/**
 * Combien de personnes le compteur de session doit ajouter.
 *
 * <p>Le serveur dit combien viennent d'entrer PAR CE SCAN. L'ecran ajoutait 1,
 * ce qui comptait un groupe de trois pour une personne. Un serveur d'avant F3.2
 * ne donne pas ce nombre : on retombe alors sur 1, soit le comportement
 * precedent, jamais sur zero.</p>
 */
export function enteredByThisScan(entered: number | null | undefined): number {
  const value = Number(entered ?? 0);
  return Number.isFinite(value) && value > 0 ? Math.round(value) : 1;
}

/** Les choix du selecteur « combien entrent » ; `null` fait entrer tout le groupe. */
export const CHECK_IN_PARTY_CHOICES: (number | null)[] = [null, 1, 2, 3, 4, 5];

/** Le libelle d'un choix, pour le bouton et pour la liste. */
export function partyChoiceLabel(choice: number | null): string {
  if (choice === null) return 'Tout le groupe';
  return `${choice} ${choice > 1 ? 'personnes' : 'personne'}`;
}
