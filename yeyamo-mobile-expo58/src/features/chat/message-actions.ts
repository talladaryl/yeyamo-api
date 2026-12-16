/**
 * L'appui long sur un message : ce que le menu propose, et jusqu'à quand
 * (C6c G4).
 *
 * <p>Un seul endroit décide des options, de leur ordre et de leur état, pour que
 * la feuille, l'écran et les tests parlent de la même règle. Ce fichier ne fait
 * que REFLÉTER le serveur : la fenêtre de soixante secondes est mesurée par lui,
 * à partir de `sentAt`, et il répond 403 `EDIT_WINDOW_EXPIRED` ou
 * `DELETE_WINDOW_EXPIRED` au-delà. L'interface grise par avance pour ne pas
 * faire tenter un geste déjà perdu.</p>
 */

/** La fenêtre, en secondes, telle que le serveur l'applique. */
export const MESSAGE_ACTION_WINDOW_SECONDS = 60;

/** Ce que le serveur répond au-delà, et ce que le mobile en dit. */
export const WINDOW_EXPIRED_MESSAGE = 'Le délai de 60 secondes est dépassé.';

export type MessageActionKey =
  | 'copy'
  | 'forward'
  | 'pin'
  | 'edit'
  | 'delete-for-me'
  | 'delete-for-all';

export interface MessageActionDescriptor {
  key: MessageActionKey;
  label: string;
  /** Nom d'icône Feather. */
  icon: string;
  tone?: 'default' | 'destructive';
  /** Visible mais inactive : le délai est passé. Grisée, jamais masquée. */
  disabled?: boolean;
}

/**
 * Le décalage entre l'horloge du téléphone et celle du serveur, en
 * millisecondes.
 *
 * <p>Positif quand le téléphone est EN AVANCE. Estimé à partir d'une date
 * produite par le serveur — celle du dernier message reçu — et de l'heure locale
 * au moment où elle est lue. Sans cette correction, un téléphone en avance de
 * deux minutes grise « Modifier » dès l'envoi, et un téléphone en retard laisse
 * tenter un geste que le serveur refusera.</p>
 *
 * <p>Une date illisible rend 0 : aucune correction vaut mieux qu'une correction
 * fausse.</p>
 */
export function estimateServerClockOffsetMs(serverDate?: string | null, deviceNowMs = Date.now()): number {
  if (!serverDate) return 0;
  const serverMs = Date.parse(serverDate);
  if (!Number.isFinite(serverMs)) return 0;
  return deviceNowMs - serverMs;
}

export interface MessageWindowInput {
  /** `sentAt` du serveur, en ISO. */
  sentAt?: string | null;
  /** L'heure locale de référence. */
  nowMs?: number;
  /** Le décalage estimé, de `estimateServerClockOffsetMs`. */
  offsetMs?: number;
  windowSeconds?: number;
}

export interface MessageWindow {
  /** Millisecondes restantes, jamais négatives. */
  remainingMs: number;
  expired: boolean;
}

/**
 * Ce qu'il reste de la fenêtre, vu avec l'horloge du serveur.
 *
 * <p>`nowMs - offsetMs` ramène l'heure locale sur celle du serveur : c'est elle
 * qui tranche, parce que c'est elle qui tranchera vraiment.</p>
 */
export function messageActionWindow({
  sentAt, nowMs = Date.now(), offsetMs = 0, windowSeconds = MESSAGE_ACTION_WINDOW_SECONDS,
}: MessageWindowInput): MessageWindow {
  const sentMs = sentAt ? Date.parse(sentAt) : Number.NaN;
  if (!Number.isFinite(sentMs)) return { remainingMs: 0, expired: true };
  const serverNow = nowMs - offsetMs;
  const remaining = sentMs + windowSeconds * 1000 - serverNow;
  return { remainingMs: Math.max(0, remaining), expired: remaining <= 0 };
}

export interface MessageMenuState {
  /** Le message est de la personne qui regarde. */
  isOwn: boolean;
  /** Il porte un texte copiable. */
  hasText: boolean;
  /** Il a été supprimé pour tous. */
  isDeleted: boolean;
  /** La personne a le droit d'épingler ici : groupe → administration, direct → les deux. */
  canPin: boolean;
  /** Il est déjà épinglé. */
  isPinned: boolean;
  /** La fenêtre de soixante secondes est passée, selon l'horloge du serveur. */
  expired: boolean;
}

/**
 * Les options du menu, dans l'ordre imposé par C6c G4.
 *
 * <p>« Modifier » et « Supprimer pour tous » restent VISIBLES et deviennent
 * grisées au-delà du délai : les masquer ferait croire qu'elles n'ont jamais
 * existé. Elles n'apparaissent pas du tout sur le message d'un autre — là, ce
 * n'est pas une question de délai mais de droit.</p>
 *
 * <p>Un message supprimé pour tous n'a plus rien à copier, transférer, épingler
 * ni modifier : il ne reste que « Supprimer pour moi », qui retire l'entrefilet
 * « Ce message a été supprimé » de sa propre vue.</p>
 */
export function messageActions(state: MessageMenuState): MessageActionDescriptor[] {
  const actions: MessageActionDescriptor[] = [];
  if (state.isDeleted) {
    actions.push({ key: 'delete-for-me', label: 'Supprimer pour moi', icon: 'eye-off', tone: 'destructive' });
    return actions;
  }
  if (state.hasText) {
    actions.push({ key: 'copy', label: 'Copier', icon: 'copy' });
  }
  actions.push({ key: 'forward', label: 'Transférer', icon: 'corner-up-right' });
  if (state.canPin) {
    actions.push({
      key: 'pin',
      label: state.isPinned ? 'Désépingler' : 'Épingler',
      icon: 'paperclip',
    });
  }
  if (state.isOwn && state.hasText) {
    actions.push({ key: 'edit', label: 'Modifier', icon: 'edit-2', disabled: state.expired });
  }
  actions.push({ key: 'delete-for-me', label: 'Supprimer pour moi', icon: 'eye-off', tone: 'destructive' });
  if (state.isOwn) {
    actions.push({
      key: 'delete-for-all',
      label: 'Supprimer pour tous',
      icon: 'trash-2',
      tone: 'destructive',
      disabled: state.expired,
    });
  }
  return actions;
}
