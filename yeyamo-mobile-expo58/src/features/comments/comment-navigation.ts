import { resolveFeedAuthorNavigation, type FeedAuthorNavigation } from '@/features/feed/feed.identity';
import { isProfileUuid } from '@/utils/profile-route';
import type { Comment } from './types';

/**
 * Où mène l'appui sur l'auteur d'un commentaire (C6b C1).
 *
 * <p>La décision est celle du fil, réutilisée telle quelle
 * ({@link resolveFeedAuthorNavigation}) : son propre nom ouvre l'onglet profil,
 * celui d'un autre son profil public, et un auteur non résolu n'ouvre RIEN.</p>
 *
 * <p>Un compte supprimé ou indisponible est traité comme non résolu : il ne
 * désigne plus personne de joignable, et `CommentItem` l'affiche déjà en
 * silhouette grise.</p>
 */
export function commentAuthorDestination(
  viewer: { authUserId?: string | null; profileId?: string | null },
  comment: Pick<Comment, 'user'>,
): FeedAuthorNavigation {
  const state = comment.user.account_state ?? 'ACTIVE';
  if (state !== 'ACTIVE') return { isOwnPost: false, destination: 'UNRESOLVED_AUTHOR', profileId: null };
  const profileId = isProfileUuid(comment.user.id) ? String(comment.user.id) : null;
  return resolveFeedAuthorNavigation(
    { authUserId: viewer.authUserId ?? null, profileId: viewer.profileId ?? null },
    { authUserId: null, profileId },
  );
}
