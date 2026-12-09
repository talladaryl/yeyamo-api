import type { EntityId } from '@/types/api.types';

const UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;

/** Toute version d'UUID : le serveur seul decide si le profil existe. */
export function isProfileUuid(value: unknown): value is string {
  return typeof value === 'string' && UUID.test(value);
}

/**
 * La route d'un profil public, par son id.
 *
 * <p>`username` est fabrique a partir du nom affiche (`fallbackUser`) : il
 * n'identifie personne cote serveur. Il ne sert qu'au mode demo, dont les ids ne
 * sont pas des UUID.</p>
 */
export function profileHref(profile: { id?: EntityId | null; username: string }): `/(profile)/${string}` {
  return `/(profile)/${isProfileUuid(profile.id) ? profile.id : encodeURIComponent(profile.username)}`;
}
