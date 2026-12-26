import type { EntityId, UserSummary, MediaAttachment } from '@/types/api.types';

export interface FeedPost {
  id: EntityId;
  type: 'video' | 'image' | 'carousel' | 'text';
  caption: string | null;
  media: MediaAttachment[];
  author: UserSummary;
  /** Auth subject remains distinct from the social-profile UUID. */
  author_auth_user_id?: string;
  /** Canonical social UUID, absent for a legacy/unresolved author. */
  author_profile_id?: EntityId | null;
  /** Server-derived relationship state for the current authenticated viewer. */
  author_is_following?: boolean;
  likes_count: number;
  comments_count: number;
  shares_count: number;
  is_liked: boolean;
  is_saved: boolean;
  place_tag: { id: EntityId; name: string; location?: string; region_id?: number } | null;
  comments?: PostComment[];
  linked_content?: { type: 'proverb' | 'recipe' | 'artwork' | 'artist' | 'language' | 'culture'; id: string; label: string };
  linkedContent?: { type: 'PROVERB' | 'RECIPE'; id: string; title: string | null } | null;
  /** Canonical content reference emitted by feed-service (for example EVENT). */
  reference_type?: string | null;
  reference_id?: string | null;
  /**
   * Le titre de l'élément associé, figé à l'écriture par content-service
   * (C6c L2).
   *
   * <p>Présent sur l'écran de détail, qui lit `GET /posts/{id}`. ABSENT des
   * cartes du fil : feed-service sert sa propre projection, qui ne porte pas
   * encore cette colonne. La carte montre alors le libellé du type seul, ce que
   * L3 prévoit explicitement.</p>
   */
  reference_title?: string | null;
  /**
   * T2-D 5.2 : `ACTIVE` ou `CANCELLED`. Absent se lit comme actif.
   *
   * <p>`CANCELLED` fait dire « Événement annulé » à la carte et désactive ses
   * actions ; la publication, elle, reste visible.</p>
   */
  reference_state?: string | null;
  /**
   * `OUTING` ou `EVENT` pour une référence `EVENT` (T2-C 2.4).
   *
   * <p>Une sortie et un événement partagent le même `reference_type` : c'est ce
   * champ qui les distingue, et qui fait porter à la carte « Accéder au groupe »
   * plutôt que « Voir l'événement ». Absent d'une publication d'avant T2-C.</p>
   */
  reference_subtype?: string | null;
  created_at: string;
  /** Non nul quand l'auteur a corrige sa legende : la carte affiche « Modifié ». */
  edited_at?: string | null;
  /**
   * Épinglée sur le profil de son auteur (C6c P3).
   *
   * <p>Renseignée par `GET /posts/{id}`, donc connue sur l'écran de détail.
   * Absente des cartes du fil, que feed-service sert depuis sa propre
   * projection : `undefined` veut dire « pas encore lue », jamais « non
   * épinglée ».</p>
   */
  pinned?: boolean;
  /** Faux quand l'auteur a fermé les commentaires (C6c X3). Même remarque. */
  comments_enabled?: boolean;
  /** PUBLISHED, ARCHIVED… tel que servi par content-service (C6c X3). */
  status?: string | null;
  /** False only when a real media metadata lookup failed; the media ID is retained. */
  media_metadata_complete?: boolean;
}

export type OrganicFeedItem = FeedPost & { item_kind?: 'organic' };

export interface SponsoredFeedItem {
  item_kind: 'sponsored';
  id: string;
  delivery_id: string;
  campaign_id: string;
  sponsor: UserSummary;
  media: MediaAttachment[];
  caption: string | null;
  cta: { label: string };
  promoted_entity: { type: 'place' | 'event' | 'post' | 'partner'; id: EntityId };
  impression_tracking_token: string;
  click_tracking_token: string;
}

export type FeedItem = OrganicFeedItem | SponsoredFeedItem;

export function isSponsoredFeedItem(item: FeedItem): item is SponsoredFeedItem {
  return item.item_kind === 'sponsored';
}

export interface PostComment {
  id: string;
  author: UserSummary;
  text: string;
  likes_count: number;
  is_liked: boolean;
  parent_id?: EntityId | null;
  created_at: string;
}

export type FeedAudience = 'FOR_YOU' | 'FOLLOWING';
