import { getMediaAttachment } from '@/features/media/media.api';
import { apiDelete, apiGet, apiPost } from '@/services/api/client';
import { fallbackUser, mediaContentUrl } from '@/services/api/contracts';
import type { EntityId } from '@/types/api.types';
import type { Story, StoryCaptionStyle, StoryViewPayload } from './types';
import { socialApi, type ContentAuthorIdentity } from '@/features/social/social.api';
import { traceStoryRuntime } from '@/features/social/social.runtime-trace';

interface BackendStory {
  id: string;
  authorId: string;
  mediaId: string;
  caption: string | null;
  createdAt: string;
  captionStyle?: {
    fontFamily: StoryCaptionStyle['font_family'];
    bold: boolean;
    italic: boolean;
    underline: boolean;
    strikethrough: boolean;
  } | null;
  expiresAt: string;
  viewCount: number;
  viewedByMe: boolean;
  durationSeconds: number;
  referenceType?: string | null;
  referenceId?: string | null;
  /** La publication remise en avant par cette story (C6c P4). */
  sharedPostId?: string | null;
}

/** Une vue d'une story, telle que son auteur la voit (C5 K4). */
export interface StoryViewerEntry {
  authUserId: string;
  /** Absent quand le profil n'est plus resoluble : la ligne reste affichable. */
  profileId: string | null;
  displayName: string;
  avatarUrl: string | null;
  certified: boolean;
  viewedAt: string;
}

export interface StoryViewersPage {
  viewers: StoryViewerEntry[];
  nextCursor: string | null;
  totalCount: number;
}

interface BackendStoryViewersPage {
  viewers: { viewerId: string; viewedAt: string }[];
  nextCursor: string | null;
  totalCount: number;
}

export interface CreateStoryPayload {
  mediaId: EntityId;
  caption?: string;
  durationSeconds: number;
  /** Stable for a retry of one editor submission, never derived from media. */
  captionStyle?: StoryCaptionStyle;
  idempotencyKey?: string;
  /**
   * La publication partagée en story (C6c P4).
   *
   * <p>`mediaId` doit être l'un de ses médias : aucun fichier n'est renvoyé, la
   * story réutilise celui de la publication. Le serveur le vérifie.</p>
   */
  sharedPostId?: EntityId;
}

function mapAuthor(story: BackendStory, identity?: ContentAuthorIdentity) {
  return identity ? {
    id: identity.profileId,
    username: identity.profileId,
    display_name: identity.displayName,
    avatar_url: identity.avatarUrl,
    is_verified: false,
    account_state: identity.accountState ?? 'ACTIVE',
    /**
     * CP 3.1. La certification arrivait bien dans l'identite resolue, et etait
     * perdue ICI : l'en-tete d'une story de partenaire n'affichait donc aucun
     * badge. Meme prudence que le fil : un compte supprime ou indisponible n'en
     * porte jamais, sans dependre du serveur pour cela.
     */
    certified: identity.accountState === 'ACTIVE' || identity.accountState === undefined
      ? identity.certified === true
      : false,
  } : fallbackUser(story.authorId);
}

async function mapStory(story: BackendStory, identity?: ContentAuthorIdentity): Promise<Story> {
  let media: Story['media'];
  try {
    media = await getMediaAttachment(story.mediaId);
  } catch {
    // The id itself is real. Keep the story usable if metadata is temporarily
    // unavailable; a later fetch resolves its real image/video type.
    media = {
      id: story.mediaId,
      url: mediaContentUrl(story.mediaId),
      thumbnail_url: null,
      type: 'image',
      width: 0,
      height: 0,
      duration_seconds: null,
    };
  }

  return {
    id: story.id,
    author: mapAuthor(story, identity),
    author_auth_user_id: story.authorId,
    media,
    text: story.caption ?? undefined,
    reference_type: story.referenceType ?? undefined,
    caption_style: story.captionStyle ? {
      font_family: story.captionStyle.fontFamily,
      bold: story.captionStyle.bold,
      italic: story.captionStyle.italic,
      underline: story.captionStyle.underline,
      strikethrough: story.captionStyle.strikethrough,
    } : undefined,
    reference_id: story.referenceId ?? null,
    shared_post_id: story.sharedPostId ?? null,
    views_count: story.viewCount,
    viewed: story.viewedByMe,
    duration_seconds: story.durationSeconds,
    expires_at: story.expiresAt,
    created_at: story.createdAt,
  };
}

export const storyApi = {
  getStories: async (): Promise<{ data: Story[] }> => {
    traceStoryRuntime('STORY_ACTIVE_QUERY', { flow: 'story', method: 'GET', url: '/stories' });
    const stories = await apiGet<BackendStory[]>('/stories');
    let identities: ContentAuthorIdentity[] = [];
    try {
      identities = await socialApi.resolveContentAuthorIdentities(stories.map((story) => story.authorId));
    } catch (error) {
      // A profile lookup cannot be allowed to hide canonical active stories.
      traceStoryRuntime('STORY_AUTHOR_RESOLUTION_ERROR', { flow: 'story', requestedAuthorCount: stories.length, errorType: error instanceof Error ? error.name : 'UnknownError' });
    }
    traceStoryRuntime('STORY_AUTHOR_RESOLUTION', { flow: 'story', requestedAuthorCount: stories.length, resolvedAuthorCount: identities.length });
    const byAuthUserId = new Map(identities.map((identity) => [identity.authUserId, identity]));
    const mapped = await Promise.all(stories.map((story) => mapStory(story, byAuthUserId.get(story.authorId))));
    traceStoryRuntime('STORY_ACTIVE_RESPONSE', { flow: 'story', method: 'GET', url: '/stories', receivedState: mapped.length, status: 200 });
    return { data: mapped };
  },

  getStory: async (storyId: EntityId): Promise<{ data: Story }> => {
    const story = await apiGet<BackendStory>(`/stories/${storyId}`);
    const [identity] = await socialApi.resolveContentAuthorIdentities([story.authorId]);
    return { data: await mapStory(story, identity) };
  },

  createStory: async (payload: CreateStoryPayload): Promise<{ data: Story }> => {
    try {
      traceStoryRuntime('STORY_CREATE_REQUEST', { flow: 'story', method: 'POST', url: '/stories', mediaId: String(payload.mediaId) });
      const { idempotencyKey, captionStyle, ...body } = payload;
      const created = await apiPost<BackendStory>('/stories', {
        ...body,
        captionStyle: captionStyle ? {
          fontFamily: captionStyle.font_family,
          bold: captionStyle.bold,
          italic: captionStyle.italic,
          underline: captionStyle.underline,
          strikethrough: captionStyle.strikethrough,
        } : undefined,
      }, {
        headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
        yeyamoTrace: { flow: 'story', stage: 'STORY_CREATE' },
      });
      let identity: ContentAuthorIdentity | undefined;
      try {
        [identity] = await socialApi.resolveContentAuthorIdentities([created.authorId]);
      } catch (error) {
        traceStoryRuntime('STORY_AUTHOR_RESOLUTION_ERROR', { flow: 'story', requestedAuthorCount: 1, errorType: error instanceof Error ? error.name : 'UnknownError' });
      }
      const mapped = await mapStory(created, identity);
      traceStoryRuntime('STORY_CREATE_RESPONSE', { flow: 'story', storyId: String(mapped.id), status: 201, expectedState: 'active' });
      return { data: mapped };
    } catch (error) {
      traceStoryRuntime('STORY_CREATE_ERROR', { flow: 'story', url: '/stories', errorType: error instanceof Error ? error.name : 'UnknownError' });
      throw error;
    }
  },

  /**
   * Qui a vu cette story (C5 K4). Le serveur ne renvoie que des identifiants et
   * des instants ; les noms et les photos viennent du lot d'identites, celui que
   * le fil utilise deja. Une identite manquante ne fait pas disparaitre la vue.
   */
  getViewers: async (storyId: EntityId, cursor?: string | null): Promise<StoryViewersPage> => {
    const page = await apiGet<BackendStoryViewersPage>(`/stories/${storyId}/viewers`, {
      params: cursor ? { cursor } : undefined,
    });
    const rows = Array.isArray(page?.viewers) ? page.viewers : [];
    let identities: ContentAuthorIdentity[] = [];
    try {
      identities = await socialApi.resolveContentAuthorIdentities(rows.map((row) => row.viewerId));
    } catch (error) {
      traceStoryRuntime('STORY_VIEWERS_IDENTITY_ERROR', {
        flow: 'story-viewers', requestedAuthorCount: rows.length,
        errorType: error instanceof Error ? error.name : 'UnknownError',
      });
    }
    const byAuthUserId = new Map(identities.map((identity) => [identity.authUserId, identity]));
    return {
      viewers: rows.map((row) => {
        const identity = byAuthUserId.get(row.viewerId);
        const deleted = identity?.accountState === 'DELETED';
        return {
          authUserId: row.viewerId,
          profileId: identity && !deleted ? identity.profileId : null,
          displayName: deleted
            ? 'Compte supprimé'
            : identity?.displayName || fallbackUser(row.viewerId).display_name,
          avatarUrl: deleted ? null : identity?.avatarUrl ?? null,
          certified: identity?.accountState !== 'DELETED' && identity?.certified === true,
          viewedAt: row.viewedAt,
        };
      }),
      nextCursor: page?.nextCursor ?? null,
      totalCount: typeof page?.totalCount === 'number' ? page.totalCount : rows.length,
    };
  },

  markViewed: (payload: StoryViewPayload) =>
    apiPost<void>(`/stories/${payload.story_id}/view`),

  /**
   * Supprime SA story (C6b-2 S2).
   *
   * <p>Le serveur seul decide : il verifie la propriete et repond 403 sinon,
   * 404 si la story est deja supprimee. Le mobile ne fait que refleter.</p>
   */
  remove: async (storyId: EntityId): Promise<void> => {
    traceStoryRuntime('STORY_DELETE_REQUEST', { flow: 'story', storyId: String(storyId) });
    await apiDelete<void>(`/stories/${storyId}`);
    traceStoryRuntime('STORY_DELETE_RESPONSE', { flow: 'story', storyId: String(storyId), status: 204 });
  },
};
