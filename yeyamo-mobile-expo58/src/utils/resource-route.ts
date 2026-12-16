import type { EntityId } from '@/types/api.types';
import { isProfileUuid, profileHref } from './profile-route';

/**
 * The mobile app receives resource references from several services (saves,
 * notifications, campaigns). Keep their routing in one allow-listed place so
 * an unknown payload can never generate an arbitrary in-app route.
 */
export type ResourceType =
  | 'post'
  | 'place'
  | 'place_suggestion'
  | 'event'
  | 'experience'
  | 'story'
  | 'profile'
  | 'collection'
  | 'culture'
  | 'proverb'
  | 'recipe'
  | 'language_lesson'
  | 'challenge'
  | 'artwork'
  | 'artisan'
  | 'order'
  | 'reservation'
  | 'conversation';

export type ResourceRouteInput = {
  type?: string | null;
  id?: EntityId | null;
  metadata?: Record<string, unknown> | null;
};

export type ResourceRouteResolution =
  | { href: string; type: ResourceType }
  | { href: null; type: null; reason: 'missing-reference' | 'unsupported-type' | 'missing-profile-username' };

const aliases: Record<string, ResourceType> = {
  post: 'post',
  place: 'place',
  place_suggestion: 'place_suggestion',
  event: 'event',
  experience: 'experience',
  story: 'story',
  profile: 'profile',
  collection: 'collection',
  culture: 'culture',
  culture_content: 'culture',
  // C6c L1/L3. Un proverbe et une recette sont des contenus culturels, mais ils
  // ont chacun leur propre écran de détail : les y envoyer évite un détour.
  proverb: 'proverb',
  recipe: 'recipe',
  language_lesson: 'language_lesson',
  challenge: 'challenge',
  culture_challenge: 'challenge',
  artwork: 'artwork',
  artisan: 'artisan',
  order: 'order',
  artwork_order: 'order',
  reservation: 'reservation',
  booking: 'reservation',
  conversation: 'conversation',
};

function normalizeType(value?: string | null): ResourceType | null {
  if (!value) return null;
  return aliases[value.trim().toLowerCase()] ?? null;
}

function profileUsername(metadata?: Record<string, unknown> | null): string | null {
  const username = metadata?.username ?? metadata?.handle;
  return typeof username === 'string' && username.trim() ? username.trim() : null;
}

export function resolveResourceRoute({ type, id, metadata }: ResourceRouteInput): ResourceRouteResolution {
  const normalizedType = normalizeType(type);
  if (!normalizedType || id === null || id === undefined || String(id).trim() === '') {
    return { href: null, type: null, reason: !normalizedType ? 'unsupported-type' : 'missing-reference' };
  }

  if (normalizedType === 'profile') {
    if (isProfileUuid(id)) return { href: profileHref({ id, username: '' }), type: normalizedType };
    const username = profileUsername(metadata);
    return username
      ? { href: `/(profile)/${encodeURIComponent(username)}`, type: normalizedType }
      : { href: null, type: null, reason: 'missing-profile-username' };
  }

  const encodedId = encodeURIComponent(String(id));
  const routes: Record<Exclude<ResourceType, 'profile'>, string> = {
    post: `/(post)/${encodedId}`,
    place: `/(places)/${encodedId}`,
    // place-service does not expose a user detail endpoint for suggestions;
    // the authenticated list is the only supported destination.
    place_suggestion: '/(profile)/place-suggestions',
    event: `/(events)/${encodedId}`,
    experience: `/(experiences)/${encodedId}`,
    story: `/(story)/${encodedId}`,
    collection: `/(collections)/${encodedId}`,
    culture: `/(explore)/culture/${encodedId}`,
    proverb: `/(explore)/proverbs/${encodedId}`,
    recipe: `/(explore)/recipes/${encodedId}`,
    language_lesson: `/(explore)/language-lessons/${encodedId}`,
    challenge: `/(explore)/challenges/${encodedId}`,
    artwork: `/(explore)/artworks/${encodedId}`,
    artisan: `/(explore)/artisans/${encodedId}`,
    order: `/(profile)/artwork-orders/${encodedId}`,
    // No booking detail route exists yet. The real, backed list remains the
    // safe fallback instead of routing to a fabricated detail screen.
    reservation: '/(profile)/reservations',
    conversation: `/(chat)/${encodedId}`,
  };

  return { href: routes[normalizedType], type: normalizedType };
}
