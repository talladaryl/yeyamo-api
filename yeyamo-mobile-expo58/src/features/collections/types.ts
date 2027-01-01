// Types pour le système de collections
import type { Place } from '@/features/explore/types';
import type { EntityId } from '@/types/api.types';

export interface Collection {
  id: EntityId;
  name: string;
  description?: string;
  cover_image_url?: string;
  places: CollectionPlace[];
  places_count: number;
  visibility: 'private' | 'public';
  owner_id: EntityId;
  created_at: string;
  updated_at: string;
}

export interface CollectionPlace extends Place {
  added_at: string;
  is_priority?: boolean; // Flag rouge
  note?: string;
}

export interface CollectionSummary {
  id: EntityId;
  name: string;
  cover_image_url?: string;
  places_count: number;
  /** Summaries do not currently contain isPublic in the backend contract. */
  visibility?: 'private' | 'public';
}

export interface CreateCollectionInput {
  name: string;
  description?: string;
  cover_image_url?: string;
  visibility: 'private' | 'public';
}

export interface UpdateCollectionInput {
  name?: string;
  description?: string;
  cover_image_url?: string;
  visibility?: 'private' | 'public';
}

export interface AddToCollectionInput {
  collection_id: EntityId;
  place_id: EntityId;
  is_priority?: boolean;
  note?: string;
}

export type CollectionTab = 'saved' | 'public';

/*
 * T2c. Le LIBELLE et la DESCRIPTION ont quitte cette constante : places hors
 * d'un composant, ils etaient figes a la langue de la compilation. Restent la
 * valeur -- celle que le serveur attend -- l'icone, et les deux CLES.
 */
export const VISIBILITY_OPTIONS = [
  {
    value: 'private' as const,
    labelKey: 'collections.visibilityPrivate',
    descriptionKey: 'collections.visibilityPrivateHint',
    icon: 'lock-closed',
  },
  {
    value: 'public' as const,
    labelKey: 'collections.visibilityPublic',
    descriptionKey: 'collections.visibilityPublicHint',
    icon: 'earth',
  },
] as const;
