// Types pour le Social Graph
import type { EntityId, UserSummary } from '@/types/api.types';

export interface SocialStats {
  followers_count: number;
  following_count: number;
  posts_count: number;
}

export interface UserProfile extends UserSummary {
  bio?: string;
  city?: string;
  cover_url?: string;
  followers_count: number;
  following_count: number;
  posts_count: number;
  is_following: boolean;
  is_followed_by: boolean;
  created_at: string;
}

export interface UserSearchResult extends UserSummary {
  content_author_id?: string;
  bio?: string;
  city?: string;
  followers_count: number;
  following_count?: number;
  is_following: boolean;
  mutual_friends_count: number;
  /** T2-A 1.3. Voir {@link FollowUser.content_visible}. Absent vaut « ouvert ». */
  content_visible?: boolean;
}

export interface FollowUser extends UserSummary {
  content_author_id?: string;
  bio?: string;
  city?: string;
  followers_count: number;
  following_count?: number;
  is_following: boolean;
  is_followed_by: boolean;
  /**
   * T2-A 1.3. Si le CONTENU de ce compte est ouvert au spectateur.
   *
   * <p>`UserProfileSummaryResponse.contentVisible`. Un compte privé répond
   * désormais 200 — nommé, avec son avatar et son badge — et ce drapeau à faux :
   * l'écran affiche « Ce compte est privé » à la place de ses publications, au
   * lieu de « Profil indisponible » pour un compte parfaitement actif.</p>
   *
   * <p>Facultatif : un serveur d'avant T2-A ne l'envoie pas, et absent vaut
   * « ouvert », c'est-à-dire le comportement d'avant.</p>
   */
  content_visible?: boolean;
}

export interface SuggestionUser extends UserSummary {
  bio?: string;
  city?: string;
  followers_count: number;
  mutual_friends_count: number;
  reason: string; // "Based on your interests", "Popular in Yaoundé", etc.
}

export interface ActivityItem {
  id: string;
  type: 'like' | 'comment' | 'follow' | 'post' | 'event';
  user: UserSummary;
  target_user?: UserSummary;
  post?: {
    id: EntityId;
    thumbnail_url: string;
  };
  event?: {
    id: EntityId;
    title: string;
  };
  content?: string;
  created_at: string;
}

export interface SearchFilters {
  query?: string;
  location?: string;
  gender?: 'all' | 'male' | 'female';
  interests?: string[];
}

export interface SocialSettings {
  privacy: {
    profile_visibility: 'public' | 'followers' | 'private';
    show_activity: boolean;
    show_followers: boolean;
    show_following: boolean;
  };
  notifications: {
    new_followers: boolean;
    follow_requests: boolean;
    mentions: boolean;
    activity_updates: boolean;
  };
  preferences: {
    allow_suggestions: boolean;
    allow_messages_from_strangers: boolean;
  };
}
