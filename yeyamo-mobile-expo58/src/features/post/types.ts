import type { EntityId } from '@/types/api.types';

export type PostType = 'video' | 'image' | 'carousel' | 'story';

export interface CreatePostPayload {
  type: PostType;
  caption?: string;
  place_id?: EntityId;
  media_ids: EntityId[];
  target_type?: 'PROVERB' | 'RECIPE';
  target_id?: string;
  /**
   * L'élément associé, pour les types qui ne sont pas une cible culturelle
   * (C6c L1) : un lieu, un événement, une œuvre, un artisan, un défi.
   *
   * <p>Un proverbe et une recette continuent de passer par
   * `target_type`/`target_id` : c'est ce couple que content-service valide
   * contre culture-service, et il pose lui-même `referenceType`
   * CULTURE_CONTENT.</p>
   */
  reference_type?: 'PLACE' | 'EVENT' | 'ARTWORK' | 'ARTISAN' | 'CULTURE_CHALLENGE';
  /**
   * `OUTING` ou `EVENT` pour une référence `EVENT` (T2-C 2.4).
   *
   * <p>Une sortie et un événement partagent le même `reference_type` côté
   * serveur : c'est ce champ qui les distingue. Absent d'une publication d'avant
   * T2-C — la carte garde alors « Voir l'événement ».</p>
   */
  reference_subtype?: string | null;
  reference_id?: string;
}

export interface UploadedMedia {
  id: EntityId;
  url: string;
  type: 'image' | 'video';
}
