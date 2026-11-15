import type { EntityId, UserSummary } from '@/types/api.types';

export interface Event {
  id: EntityId;
  place_id?: EntityId;
  title: string;
  description: string | null;
  cover_image_url: string | null;
  /** Raw media id, so a card can ask for the thumbnail instead of the original. */
  cover_media_id?: string | null;
  start_date: string;
  end_date: string;
  start_time?: string;
  end_time?: string;
  duration_hours?: number;
  location?: string | null;
  address?: string | null;
  city?: string | null;
  organizer?: UserSummary | null;
  participants_count: number;
  max_participants?: number;
  /** Derived from the server's capacity and confirmed registrations only. */
  remaining_capacity?: number;
  participants?: UserSummary[];
  interested_count?: number;
  is_participating: boolean;
  is_saved?: boolean;
  price: number | null;
  vip_price?: number;
  currency?: string | null;
  created_at: string;
  program?: EventProgramItem[];
  ticket_types?: EventTicket[];
  /** Server lifecycle state. A newly submitted event is not locally published. */
  status?: 'DRAFT' | 'PENDING' | 'PENDING_REVIEW' | 'PUBLISHED' | 'SUSPENDED' | 'REJECTED' | 'ARCHIVED' | 'CANCELLED' | 'COMPLETED';
  social_distribution?: {
    publishToFeed: boolean;
    publishToStory: boolean;
    feedStatus: string;
    storyStatus: string;
    feedPostId?: string | null;
    storyId?: string | null;
  };
}

export interface EventProgramItem {
  date: string;
  title: string;
  description?: string;
}

export interface EventTicket {
  id: string;
  type: 'standard' | 'vip';
  label: string;
  price: number;
  available: boolean;
}
