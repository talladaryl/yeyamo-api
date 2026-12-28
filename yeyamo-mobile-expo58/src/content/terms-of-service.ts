/**
 * AP 4.1 — le contenu des conditions d'utilisation.
 *
 * <p><strong>CE FICHIER EST À REMPLIR PAR DARYL.</strong> Les titres sont posés,
 * les corps sont vides. Aucun texte juridique n'a été rédigé ici : ce n'est pas à
 * un assistant d'écrire les engagements contractuels d'une entreprise, et un texte
 * inventé serait pire que pas de texte du tout — il engagerait YeYamo sur des
 * clauses que personne n'a relues.</p>
 *
 * <p><strong>Tant qu'un corps est vide</strong>, l'écran affiche un encart qui le
 * dit clairement et renvoie vers la version publiée sur le site. Il ne fait jamais
 * passer une section vide pour une section lue : une page juridique muette est un
 * motif de refus sur le Play Store, une page qui dit « cette section est en cours
 * de publication, voici le lien » n'en est pas un.</p>
 *
 * <p><strong>Pourquoi ici et pas dans les fichiers de traduction.</strong> Un
 * texte juridique n'est pas une chaîne d'interface : il se relit en entier, il a
 * une date de version, et le mettre dans `fr.json` obligerait à en maintenir une
 * copie anglaise dont la valeur juridique serait douteuse. La politique de
 * confidentialité, elle, est dans l'i18n pour des raisons historiques — à ne pas
 * prendre pour un modèle.</p>
 *
 * <p>Sans React : le harnais l'exerce directement.</p>
 */

export interface TermsSection {
  /** Identifiant stable, utilisé comme clé de liste et dans le harnais. */
  readonly id: string;
  /** Le titre de la section. Déjà posé. */
  readonly title: string;
  /** Le texte de la section. À remplir ; vide signifie « pas encore publié ». */
  readonly body: string;
}

/**
 * La date de la version en vigueur, au format « 28 décembre 2026 ».
 *
 * <p>Vide tant que le texte n'est pas publié. L'écran n'affiche la ligne de date
 * que si elle est remplie : afficher « Dernière mise à jour :  » serait pire que
 * de ne rien afficher.</p>
 */
export const TERMS_LAST_UPDATED = '';

/**
 * Les sections, dans l'ordre d'affichage.
 *
 * <p>L'ordre est celui d'un contrat de service : ce qu'est le service, puis le
 * compte, puis ce qu'on peut y faire, puis l'argent, puis les suites d'un
 * manquement, puis le droit applicable.</p>
 */
export const TERMS_SECTIONS: readonly TermsSection[] = [
  { id: 'object', title: 'Objet et acceptation', body: '' },
  { id: 'service', title: 'Le service YeYamo', body: '' },
  { id: 'account', title: 'Votre compte', body: '' },
  { id: 'conduct', title: 'Règles de conduite', body: '' },
  { id: 'content', title: 'Contenus que vous publiez', body: '' },
  { id: 'bookings', title: 'Réservations, billets et paiements', body: '' },
  { id: 'partners', title: 'Comptes partenaires', body: '' },
  { id: 'intellectual-property', title: 'Propriété intellectuelle', body: '' },
  { id: 'suspension', title: 'Suspension et résiliation', body: '' },
  { id: 'liability', title: 'Responsabilité', body: '' },
  { id: 'changes', title: 'Modification des conditions', body: '' },
  { id: 'law', title: 'Droit applicable et règlement des litiges', body: '' },
  { id: 'contact', title: 'Contact', body: '' },
];

/** Vrai tant qu'aucune section ne porte de texte. */
export function termsAreUnpublished(): boolean {
  return TERMS_SECTIONS.every((section) => section.body.trim() === '');
}

/** Les sections qui n'ont pas encore de texte. */
export function unpublishedSectionIds(): string[] {
  return TERMS_SECTIONS.filter((section) => section.body.trim() === '').map((section) => section.id);
}
