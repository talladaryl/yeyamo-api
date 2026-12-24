import { apiClient } from '@/services/api/client';
import { normalizeApiError } from '@/services/api/errors';
import { fallbackUser, fromSpringPage, type SpringPage } from '@/services/api/contracts';
import type { EntityId, AccountState } from '@/types/api.types';
import type {
  ActivityItem,
  FollowUser,
  SearchFilters,
  SocialSettings,
  SuggestionUser,
  UserSearchResult,
} from './types';

interface BackendProfileSummary {
  id: string;
  authUserId: string;
  displayName: string;
  avatarUrl: string | null;
  bio: string | null;
  isFollowing: boolean;
  followersCount: number;
  followingCount: number;
  /** C5 K2. Partenaire certifie (`APPROVED`). Absent vaut faux. */
  certified?: boolean;
  /** T2-A 1.3. Si le contenu de ce profil est ouvert. Absent vaut vrai. */
  contentVisible?: boolean;
  /**
   * T2-D 1.2. L'identifiant public, posé par le serveur.
   *
   * <p>Absent d'une réponse d'avant T2-D, et nul tant que le rattrapage n'est
   * pas passé : le repli reste le calcul local de `fallbackUser`.</p>
   */
  username?: string | null;
}

export interface ContentAuthorIdentity {
  profileId: string;
  authUserId: string;
  displayName: string;
  avatarUrl: string | null;
  isFollowing: boolean;
  /** `FeedAuthorIdentityResponse.accountState` (X5). Absent vaut `ACTIVE`. */
  accountState?: AccountState;
  /**
   * C5 K2. Partenaire certifie : son dossier est `APPROVED`.
   *
   * <p>Facultatif : un serveur d'avant C5 ne l'envoie pas, et absent vaut
   * « non certifie ». Le mobile n'a donc pas besoin d'attendre le deploiement
   * pour fonctionner.</p>
   */
  certified?: boolean;
}

interface BackendActivity {
  follower: BackendProfileSummary;
  followee: BackendProfileSummary;
  timestamp: string;
  activityType: string;
}

interface BackendSocialSettings {
  privacy: {
    profileVisibility: 'PUBLIC' | 'FOLLOWERS_ONLY' | 'PRIVATE';
    showActivity: boolean;
    showFollowers: boolean;
    showFollowing: boolean;
  };
  notifications: {
    newFollowers: boolean;
    followRequests: boolean;
    mentions: boolean;
    activityUpdates: boolean;
  };
  preferences: {
    allowSuggestions: boolean;
    allowMessagesFromStrangers: boolean;
  };
}

function mapFollowUser(profile: BackendProfileSummary): FollowUser {
  return {
    ...fallbackUser(profile.id, profile.displayName),
    content_author_id: profile.authUserId,
    avatar_url: profile.avatarUrl,
    bio: profile.bio ?? undefined,
    followers_count: profile.followersCount,
    following_count: profile.followingCount,
    is_following: profile.isFollowing,
    is_followed_by: false,
    // C5 K2. Le badge suit le nom : resultats de recherche, abonnes,
    // suggestions, et en-tete d'un profil public.
    certified: profile.certified === true,
    // T2-A 1.3. Un compte prive est nomme ; seul son contenu reste ferme.
    content_visible: profile.contentVisible !== false,
    /*
     * T2-D 1.2. L'identifiant du SERVEUR, quand il existe.
     *
     * `fallbackUser` le calcule à partir du nom d'affichage
     * (`contracts.ts:92`) : deux comptes du même nom obtiennent le même, et un
     * changement de nom le change en silence. Surtout, un identifiant local ne
     * peut pas résoudre un ALIAS — un ancien identifiant n'est le nom
     * d'affichage de personne. C'est ce qui rend un lien partagé fiable.
     */
    username: profile.username ?? fallbackUser(profile.id, profile.displayName).username,
  };
}

function mapSuggestion(profile: BackendProfileSummary): SuggestionUser {
  return {
    ...mapFollowUser(profile),
    mutual_friends_count: 0,
    reason: 'Suggestion Yeyamo',
  };
}

function mapSettings(settings: BackendSocialSettings): SocialSettings {
  return {
    privacy: {
      profile_visibility:
        settings.privacy.profileVisibility === 'FOLLOWERS_ONLY'
          ? 'followers'
          : settings.privacy.profileVisibility.toLowerCase() as 'public' | 'private',
      show_activity: settings.privacy.showActivity,
      show_followers: settings.privacy.showFollowers,
      show_following: settings.privacy.showFollowing,
    },
    notifications: {
      new_followers: settings.notifications.newFollowers,
      follow_requests: settings.notifications.followRequests,
      mentions: settings.notifications.mentions,
      activity_updates: settings.notifications.activityUpdates,
    },
    preferences: {
      allow_suggestions: settings.preferences.allowSuggestions,
      allow_messages_from_strangers: settings.preferences.allowMessagesFromStrangers,
    },
  };
}

export const socialApi = {
  getPublicProfile: async (profileId: EntityId): Promise<UserSearchResult> => {
    const { data } = await apiClient.get<BackendProfileSummary>(
      `/users/social/profiles/${encodeURIComponent(String(profileId))}`,
    );
    return { ...mapFollowUser(data), mutual_friends_count: 0 };
  },
  /**
   * Le profil que designe un « @identifiant », alias compris (T2-D 1.2).
   *
   * <p><strong>Ce qui ne marchait pas.</strong> L'ecran resolvait un
   * « @identifiant » par la RECHERCHE, en gardant la correspondance exacte sur
   * un identifiant que l'application avait elle-meme calcule a partir du nom
   * affiche. Un ALIAS -- l'ancien identifiant d'un partenaire renomme -- n'est le
   * nom d'affichage de personne : la recherche ne le trouvait pas, et un lien
   * partage avant le renommage menait a « Profil introuvable ».</p>
   *
   * <p>`GET /users/handle/{handle}` lit l'identifiant courant puis les alias, et
   * rend le profil. Seul son `id` est repris ici : la suite de l'ecran passe par
   * `getPublicProfile`, deja en place, ce qui evite un second mappage de la
   * meme personne.</p>
   *
   * <p>`null` quand l'identifiant ne designe personne (404), pour que l'appelant
   * puisse retomber sur son ancien chemin sans traiter d'erreur.</p>
   */
  resolveProfileIdByHandle: async (handle: string): Promise<string | null> => {
    const trimmed = handle.trim().replace(/^@/, '');
    if (!trimmed) return null;
    try {
      const { data } = await apiClient.get<{ id?: string }>(
        `/users/handle/${encodeURIComponent(trimmed)}`,
      );
      return data?.id ?? null;
    } catch (error) {
      if (normalizeApiError(error).status === 404) return null;
      throw error;
    }
  },
  resolveContentAuthorIdentities: async (authUserIds: string[]): Promise<ContentAuthorIdentity[]> => {
    const unique = [...new Set(authUserIds.filter(Boolean))];
    if (!unique.length) return [];
    // Spring reliably binds repeated parameters. Avoid Axios' bracket-array
    // encoding (`authUserIds[]`), which is not the backend's contract.
    const query = unique.map((id) => `authUserIds=${encodeURIComponent(id)}`).join('&');
    const { data } = await apiClient.get<ContentAuthorIdentity[]>(`/users/social/identities?${query}`);
    return data;
  },
  resolveMessagingIdentities: async (authUserIds: string[]): Promise<ContentAuthorIdentity[]> => {
    const unique = [...new Set(authUserIds.filter(Boolean))];
    if (!unique.length) return [];
    const query = unique.map((id) => `authUserIds=${encodeURIComponent(id)}`).join('&');
    const { data } = await apiClient.get<ContentAuthorIdentity[]>(`/users/social/messaging-identities?${query}`);
    return data;
  },
  searchUsers: async (filters: SearchFilters): Promise<UserSearchResult[]> => {
    const { data } = await apiClient.get<SpringPage<BackendProfileSummary>>(
      '/users/social/search',
      { params: { query: filters.query ?? '', page: 0, size: 20 } },
    );
    return fromSpringPage(data).data.map((profile) => ({
      ...mapFollowUser(profile),
      mutual_friends_count: 0,
    }));
  },

  getFollowing: async (userId?: EntityId): Promise<FollowUser[]> => {
    const endpoint = userId
      ? `/users/social/${userId}/following`
      : '/users/social/following';
    const { data } = await apiClient.get<SpringPage<BackendProfileSummary>>(endpoint);
    return fromSpringPage(data).data.map(mapFollowUser);
  },

  getFollowers: async (userId?: EntityId): Promise<FollowUser[]> => {
    const endpoint = userId
      ? `/users/social/${userId}/followers`
      : '/users/social/followers';
    const { data } = await apiClient.get<SpringPage<BackendProfileSummary>>(endpoint);
    return fromSpringPage(data).data.map(mapFollowUser);
  },

  getSuggestions: async (): Promise<SuggestionUser[]> => {
    const { data } = await apiClient.get<BackendProfileSummary[]>('/users/social/suggestions');
    return data.map(mapSuggestion);
  },

  getFriendSuggestions: async (): Promise<SuggestionUser[]> =>
    socialApi.getSuggestions(),

  getNetworkActivity: async (): Promise<ActivityItem[]> => {
    const { data } = await apiClient.get<BackendActivity[]>('/users/social/activity');
    return data.map((activity, index) => ({
      id: `${activity.timestamp}-${index}`,
      type: 'follow',
      user: mapFollowUser(activity.follower),
      target_user: mapFollowUser(activity.followee),
      created_at: activity.timestamp,
    }));
  },

  followUser: async (userId: EntityId): Promise<void> => {
    await apiClient.post(`/users/social/${userId}/follow`);
  },

  unfollowUser: async (userId: EntityId): Promise<void> => {
    await apiClient.delete(`/users/social/${userId}/follow`);
  },

  removeFollower: async (userId: EntityId): Promise<void> => {
    await apiClient.delete(`/users/social/followers/${userId}`);
  },

  getMutedUsers: async (): Promise<FollowUser[]> => {
    const { data } = await apiClient.get<BackendProfileSummary[]>('/users/social/muted');
    return data.map(mapFollowUser);
  },

  getBlockedUsers: async (): Promise<FollowUser[]> => {
    const { data } = await apiClient.get<BackendProfileSummary[]>('/users/social/blocked');
    return data.map(mapFollowUser);
  },

  muteUser: async (userId: EntityId): Promise<void> => {
    await apiClient.put(`/users/social/${userId}/mute`);
  },

  unmuteUser: async (userId: EntityId): Promise<void> => {
    await apiClient.delete(`/users/social/${userId}/mute`);
  },

  blockUser: async (userId: EntityId): Promise<void> => {
    await apiClient.post(`/users/social/${userId}/block`);
  },

  unblockUser: async (userId: EntityId): Promise<void> => {
    await apiClient.delete(`/users/social/${userId}/block`);
  },

  getSettings: async (): Promise<SocialSettings> => {
    const { data } = await apiClient.get<BackendSocialSettings>('/users/social/settings');
    return mapSettings(data);
  },

  updateSettings: async (settings: Partial<SocialSettings>): Promise<SocialSettings> => {
    const { data } = await apiClient.put<BackendSocialSettings>('/users/social/settings', {
      privacy: settings.privacy
        ? {
            profileVisibility:
              settings.privacy.profile_visibility === 'followers'
                ? 'FOLLOWERS_ONLY'
                : settings.privacy.profile_visibility.toUpperCase(),
            showActivity: settings.privacy.show_activity,
            showFollowers: settings.privacy.show_followers,
            showFollowing: settings.privacy.show_following,
          }
        : undefined,
      notifications: settings.notifications
        ? {
            newFollowers: settings.notifications.new_followers,
            followRequests: settings.notifications.follow_requests,
            mentions: settings.notifications.mentions,
            activityUpdates: settings.notifications.activity_updates,
          }
        : undefined,
      preferences: settings.preferences
        ? {
            allowSuggestions: settings.preferences.allow_suggestions,
            allowMessagesFromStrangers:
              settings.preferences.allow_messages_from_strangers,
          }
        : undefined,
    });
    return mapSettings(data);
  },
};
