/**
 * CP 8.4 — qui est à l'origine d'une notification, lu depuis sa charge utile.
 *
 * <p>Constat de Daryl : la liste des notifications n'affiche ni avatar ni nom,
 * seulement une icône — `mapNotification` ne remplissait jamais `user`. Le texte
 * des anciennes notifications, lui, porte l'identifiant, parce qu'il a été rendu
 * à l'écriture.</p>
 *
 * <p>L'identifiant de l'auteur est pourtant bien là : `dataJson` est la charge
 * utile de l'événement, telle quelle. Ce module dit, pour chaque type, quel
 * champ la porte — la même correspondance que
 * `EventNotificationPolicy.actorFieldsFor` côté serveur, et pour la même raison :
 * chaque producteur la nomme à sa façon.</p>
 *
 * <p>Sans React : le harnais l'exerce directement.</p>
 */

/** Les champs qui portent l'auteur, par type de notification. */
const ACTOR_FIELDS: Record<string, readonly string[]> = {
  'messaging.message.sent': ['senderId'],
  'messaging.group.message.sent': ['senderId'],
  'social.followed': ['followerAuthUserId'],
  'interaction.like.added': ['userId', 'authorId'],
  'interaction.post.shared': ['userId', 'authorId'],
  'interaction.comment.created': ['authorId', 'userId'],
  // Les types « produit » que le mobile reçoit aussi.
  MESSAGE_RECEIVED: ['senderId'],
  POST_LIKED: ['userId', 'authorId'],
  POST_REPOSTED: ['userId', 'authorId'],
  COMMENT_REPLIED: ['authorId', 'userId'],
};

/**
 * L'identifiant de compte de l'auteur, ou null.
 *
 * <p>Null pour tout ce qui n'a pas d'auteur — une décision d'administration, un
 * rappel d'événement : la liste garde alors son icône, ce qui est juste.</p>
 */
export function actorIdOf(
  type: string | null | undefined,
  metadata: Record<string, unknown> | null | undefined,
): string | null {
  if (!type || !metadata) return null;
  const fields = ACTOR_FIELDS[type];
  if (!fields) return null;
  for (const field of fields) {
    const value = metadata[field];
    if (typeof value === 'string' && value.trim()) return value.trim();
    if (typeof value === 'number' && Number.isFinite(value)) return String(value);
  }
  return null;
}

/** Les identifiants d'auteur d'une liste, sans doublon. */
export function actorIdsOf(
  notifications: readonly { type?: string | null; target_metadata?: Record<string, unknown> | null }[],
): string[] {
  const seen = new Set<string>();
  for (const notification of notifications) {
    const id = actorIdOf(notification.type, notification.target_metadata);
    if (id) seen.add(id);
  }
  return [...seen];
}
