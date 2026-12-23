import type { ContentAuthorIdentity } from './social.api';
import type { AccountState } from '@/types/api.types';

/**
 * L'auteur d'un contenu, tel qu'on l'affiche. UNE fonction, pour tout (T2-A 1.2).
 *
 * <p><strong>Le défaut corrigé.</strong> Trois fonctions faisaient le même
 * travail, chacune à sa façon : `mapAuthor` du fil, `mapAuthor` des stories, et
 * `withActors` des notifications. Elles ne tombaient pas d'accord — la story
 * repliait sur `fallbackUser`, qui affiche « Utilisateur 4 », c'est-à-dire un
 * identifiant interne ; le fil repliait sur « Profil indisponible » ; les
 * notifications n'affichaient rien du tout. Le même compte portait donc trois
 * noms selon l'écran. Il n'y a plus qu'une règle, et un seul endroit où elle
 * vit.</p>
 *
 * <p>Toutes les surfaces l'utilisent : fil, détail d'une publication,
 * commentaires, profil, stories et notifications.</p>
 */

/** Le nom d'un compte sans profil social. Jamais nul, jamais un identifiant. */
export const UNKNOWN_ACCOUNT_NAME = 'Compte YeYamo';

/** Le nom d'un compte masqué : supprimé, suspendu, ou bloqué. */
export const UNAVAILABLE_ACCOUNT_NAME = 'Profil indisponible';

/** Le nom d'un compte effacé définitivement. */
export const DELETED_ACCOUNT_NAME = 'Compte supprimé';

export interface ResolvedAuthor {
  /** L'identifiant de profil quand il y en a un, sinon l'identifiant de compte. */
  id: string;
  username: string;
  display_name: string;
  avatar_url: string | null;
  is_verified: boolean;
  account_state: AccountState;
  certified: boolean;
}

/**
 * @param authUserId l'identifiant de compte porté par le contenu.
 * @param identity la ligne rendue par `GET /users/social/identities`, ou
 *   `undefined` si le serveur n'en a rendu aucune pour ce compte.
 */
export function mapAuthorIdentity(
  authUserId: string,
  identity?: ContentAuthorIdentity,
): ResolvedAuthor {
  if (!identity) {
    // Aucune ligne rendue : le compte n'a pas de profil social, ou la résolution
    // a échoué. Dans les deux cas il n'y a pas de profil à ouvrir, et l'écran ne
    // doit afficher ni identifiant ni nom vide.
    return {
      id: authUserId,
      username: 'compte_yeyamo',
      display_name: UNKNOWN_ACCOUNT_NAME,
      avatar_url: null,
      is_verified: false,
      account_state: 'UNAVAILABLE',
      certified: false,
    };
  }
  const state: AccountState = identity.accountState ?? 'ACTIVE';
  const reachable = state === 'ACTIVE';
  // Un compte effacé n'a plus de photo et un compte masqué n'en montre pas : le
  // serveur rend déjà `null`, mais on ne dépend pas de lui pour cela.
  return {
    id: identity.profileId ?? authUserId,
    username: identity.profileId ?? authUserId,
    display_name: displayNameFor(state, identity.displayName),
    avatar_url: reachable ? identity.avatarUrl : null,
    is_verified: false,
    account_state: state,
    // C5 K2. Un compte supprimé ou indisponible ne porte jamais de badge.
    certified: reachable && identity.certified === true,
  };
}

/** Le nom affiché, selon l'état du compte. Jamais vide, jamais un identifiant. */
function displayNameFor(state: AccountState, serverName: string | null | undefined): string {
  if (state === 'DELETED') return DELETED_ACCOUNT_NAME;
  const name = serverName?.trim();
  if (name) return name;
  return state === 'ACTIVE' ? UNKNOWN_ACCOUNT_NAME : UNAVAILABLE_ACCOUNT_NAME;
}

/** Si cet auteur a un profil que l'application peut ouvrir. */
export function isAuthorReachable(author: Pick<ResolvedAuthor, 'account_state'>): boolean {
  return author.account_state === 'ACTIVE';
}
