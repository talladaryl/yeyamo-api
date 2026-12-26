import type { Href } from 'expo-router';
import type { DiscoveryItem, DiscoveryType } from './discovery.types';

/** Returns the target service identifier from a UUID or a prefixed Discovery source id. */
export function normalizeDiscoveryId(value: string): string {
  const normalized = value.trim();
  const parts = normalized.split(':').filter(Boolean);
  return parts.at(-1) ?? '';
}

/**
 * Maps only declared Discovery types to an existing mobile detail route.
 * A null result is intentional: callers must display a controlled unavailable state.
 */
/**
 * L'identifiant à envoyer au service propriétaire (3b.1 b).
 *
 * <p><strong>Le défaut corrigé.</strong> On envoyait `sourceId` normalisé, c'est-à-dire
 * `« catalog:<assetId> »` privé de son préfixe — l'identifiant du CATALOGUE. Or
 * `GET /api/v1/places/{id}` attend l'identifiant du lieu dans place-service :
 * « Hôtel Mont Febe » porte `0e6838f8` au catalogue et `30603b89` chez
 * place-service, d'où les 404 répétés.</p>
 *
 * <p>`externalId` est exactement cet identifiant-là, et discovery le conserve
 * depuis sa migration V5. Quand il est absent — un document projeté avant —, on
 * retombe sur l'ancien comportement : mieux vaut l'ancien défaut qu'un écran qui
 * n'ouvre plus rien du tout.</p>
 */
export function targetIdOf(item: Pick<DiscoveryItem, 'sourceId'> & { externalId?: string | null }): string {
  const external = typeof item.externalId === 'string' ? item.externalId.trim() : '';
  return external || normalizeDiscoveryId(item.sourceId);
}

export function discoveryHref(
  item: Pick<DiscoveryItem, 'sourceId' | 'type'> & { externalId?: string | null },
): Href | null {
  const id = targetIdOf(item);
  if (!id) return null;

  switch (item.type as DiscoveryType) {
    case 'PLACE': return `/(places)/${id}` as Href;
    case 'EVENT': return `/(events)/${id}` as Href;
    case 'ARTWORK': return `/(explore)/artworks/${id}` as Href;
    case 'ARTISAN': return `/(explore)/artisans/${id}` as Href;
    case 'CULTURE':
    case 'CONTENT':
    case 'TRADITION': return `/(explore)/culture/${id}` as Href;
    case 'LANGUAGE': return `/(explore)/languages/${id}` as Href;
    case 'EXPERIENCE': return `/(experiences)/${id}` as Href;
    case 'DESTINATION':
    default: return null;
  }
}
