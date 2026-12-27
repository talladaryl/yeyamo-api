import type { DiscoveryItem } from '@/features/discovery/discovery.types';
import type { Event } from './types';

/**
 * Un événement d'event-service, vu comme une découverte (P1 d).
 *
 * <p><strong>Pourquoi cette traduction existe.</strong> « Pour vous » affiche des
 * `DiscoveryItem`, et son repli se nourrissait UNIQUEMENT de l'index de
 * découverte. Or cet index ne contient AUCUN document `EVENT` :
 * `DiscoveryEventConsumer` ne consomme que `catalog.events`, `content.events` et
 * `interaction.events` — c'est écrit dans `explore.tsx` depuis T2-B 4.1. Le repli
 * ne pouvait donc jamais proposer un événement, alors que le rail « Événements à
 * venir » en affiche : la seule source d'événements est event-service, en
 * direct.</p>
 *
 * <p><strong>Rien n'est inventé.</strong> `sourceId` prend la forme
 * `« event:<id> »` pour que `discoveryHref` ouvre `/(events)/<id>` par le même
 * chemin que les autres cartes, et `externalId` porte l'identifiant réel — c'est
 * lui que la navigation utilise. Aucun champ n'est rempli au hasard : ce que
 * l'événement n'a pas reste nul.</p>
 */
export function eventAsDiscoveryItem(event: Event): DiscoveryItem {
  const id = String(event.id);
  return {
    id: `event:${id}`,
    sourceId: `event:${id}`,
    externalId: id,
    type: 'EVENT',
    title: event.title,
    description: event.description ?? null,
    categoryCode: null,
    regionCode: null,
    city: event.city ?? event.location ?? null,
    countryCode: null,
    languageCodes: null,
    artisanId: null,
    verificationStatus: null,
    availabilityStatus: null,
    priceMin: null,
    priceMax: null,
    coverMediaId: event.cover_media_id ?? null,
    interactionTargetId: id,
    viewerFeedbackType: null,
  };
}
