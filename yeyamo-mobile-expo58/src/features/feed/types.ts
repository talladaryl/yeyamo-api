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
  created_at: string;
  /** Non nul quand l'auteur a corrige sa legende : la carte affiche « Modifié ». */
  edited_at?: string | null;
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
