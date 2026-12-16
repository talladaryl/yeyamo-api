/**
 * Le menu « ⋯ » d'une publication dont on est l'auteur (C6c P1).
 *
 * <p>Un seul endroit décide des options et de leur ordre, parce que le même
 * menu s'ouvre depuis deux écrans : la carte du fil et la page de détail. Deux
 * listes séparées auraient fini par diverger.</p>
 *
 * <p>Ce fichier ne contient aucune action : il décrit ce que le menu montre.
 * Les appels au serveur sont branchés par l'écran, et c'est le serveur qui
 * applique les règles — la limite de trois épingles, la propriété, l'état des
 * commentaires. L'interface ne fait que refléter.</p>
 */

export type OwnPostActionKey =
  | 'pin'
  | 'edit-caption'
  | 'comments'
  | 'share-story'
  | 'archive'
  | 'delete';

export interface OwnPostActionDescriptor {
  key: OwnPostActionKey;
  label: string;
  /** Nom d'icône Feather. */
  icon: string;
  tone?: 'default' | 'destructive';
  /** Vrai tant que l'état réel n'est pas connu : la ligne se voit, ne s'actionne pas. */
  disabled?: boolean;
}

export interface OwnPostMenuState {
  /** Épinglée sur le profil. `undefined` = pas encore lu. */
  pinned?: boolean;
  /** Commentaires ouverts. `undefined` = pas encore lu. */
  commentsEnabled?: boolean;
  /** Au moins un média : sans média, « Partager en story » n'a rien à partager. */
  hasMedia: boolean;
  /** Publication archivée : elle a quitté le profil public et le fil. */
  archived?: boolean;
}

/**
 * Les options du menu, dans l'ordre imposé par C6c P1.
 *
 * <p>Deux options dépendent d'un état que la carte du fil ne connaît pas encore
 * — feed-service sert sa propre projection, qui ne porte ni l'épingle ni l'état
 * des commentaires. Tant qu'il n'est pas lu, ces deux lignes sont présentes mais
 * inactives : montrer « Épingler » sur une publication déjà épinglée ferait agir
 * la personne à l'envers.</p>
 */
export function ownPostActions(state: OwnPostMenuState): OwnPostActionDescriptor[] {
  const archived = state.archived === true;
  const actions: OwnPostActionDescriptor[] = [];

  // 1. Épingler. Une publication archivée n'est pas sur le profil : le serveur
  //    refuse de l'épingler, donc l'option n'est pas proposée.
  if (!archived) {
    actions.push({
      key: 'pin',
      label: state.pinned === true ? 'Désépingler' : 'Épingler sur mon profil',
      icon: 'paperclip',
      disabled: state.pinned === undefined,
    });
  }

  // 2. Modifier la description.
  actions.push({ key: 'edit-caption', label: 'Modifier la description', icon: 'edit-2' });

  // 3. Commentaires.
  actions.push({
    key: 'comments',
    label: state.commentsEnabled === false ? 'Activer les commentaires' : 'Désactiver les commentaires',
    icon: 'message-circle',
    disabled: state.commentsEnabled === undefined,
  });

  // 4. Partager en story : masquée sans média, et sur une publication archivée,
  //    dont la story ne pourrait rien ouvrir.
  if (state.hasMedia && !archived) {
    actions.push({ key: 'share-story', label: 'Partager en story', icon: 'plus-circle' });
  }

  // 5. Archiver ou désarchiver.
  actions.push({
    key: 'archive',
    label: archived ? 'Désarchiver' : 'Archiver',
    icon: 'archive',
  });

  // 6. Supprimer, en dernier et en rouge.
  actions.push({
    key: 'delete',
    label: 'Supprimer la publication',
    icon: 'trash-2',
    tone: 'destructive',
  });

  return actions;
}
