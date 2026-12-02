import type { EntityId } from '@/types/api.types';

/**
 * Hote de tous les liens que l'application fabrique.
 *
 * Le Feed utilisait `yeyamo.app`, l'ecran de detail `yeyamo.com`, et les deux
 * etaient ecrits en dur dans quatre fichiers : un lien copie depuis le menu
 * d'actions et un lien partage depuis la publication ouverte ne menaient pas au
 * meme endroit. Le domaine du projet est `yeyamo.com` ; c'est la seule
 * definition, et tout nouveau lien doit partir d'ici.
 */
export const APP_LINK_HOST = 'https://yeyamo.com';

/** URL canonique d'une publication. */
export function postShareUrl(postId: EntityId): string {
  return `${APP_LINK_HOST}/posts/${postId}`;
}
