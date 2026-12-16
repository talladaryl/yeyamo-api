/**
 * Les options de l'appui long sur un membre d'un groupe (C6c G2).
 *
 * <p>Un seul endroit décide de ce que le menu propose, pour que la feuille et
 * les tests parlent de la même règle. Ce fichier ne fait que REFLÉTER le
 * serveur : `MessagingApplicationService.requireGroupAdministration` refuse de
 * toute façon toute action d'un membre ordinaire, sur le créateur, ou sur
 * soi-même — avec un 403.</p>
 */

export type GroupMemberActionKey = 'profile' | 'remove' | 'block';

export interface GroupMemberActionDescriptor {
  key: GroupMemberActionKey;
  label: string;
  /** Nom d'icône Feather. */
  icon: string;
  tone?: 'default' | 'destructive';
}

export interface GroupMemberMenuState {
  /** Le porteur est créateur ou administrateur du groupe. */
  canAdminister: boolean;
  /** Le membre visé est le créateur : intouchable. */
  isOwner: boolean;
  /** Le membre visé est le porteur lui-même. */
  isSelf: boolean;
  /** Le profil est joignable : compte actif et profil résolu. */
  canOpenProfile: boolean;
}

/**
 * Ce que le menu montre, dans l'ordre d'affichage.
 *
 * <p>« Voir le profil » n'apparaît que si un profil peut être ouvert : une
 * option qui mène à « profil introuvable » vaut moins que pas d'option. Les deux
 * actions destructrices n'apparaissent que pour l'administration du groupe, et
 * jamais sur le créateur ni sur soi-même : pour partir, « Quitter le groupe »
 * existe, et il transfère la propriété au passage.</p>
 */
export function groupMemberActions(state: GroupMemberMenuState): GroupMemberActionDescriptor[] {
  const actions: GroupMemberActionDescriptor[] = [];
  if (state.canOpenProfile) {
    actions.push({ key: 'profile', label: 'Voir le profil', icon: 'user' });
  }
  if (state.canAdminister && !state.isOwner && !state.isSelf) {
    actions.push({ key: 'remove', label: 'Retirer du groupe', icon: 'user-minus', tone: 'destructive' });
    actions.push({ key: 'block', label: 'Bloquer dans ce groupe', icon: 'slash', tone: 'destructive' });
  }
  return actions;
}
