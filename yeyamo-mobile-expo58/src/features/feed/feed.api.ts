import { apiDelete, apiGet, apiPatch, apiPost, apiPut } from '@/services/api/client';
import type { EntityId, MediaAttachment } from '@/types/api.types';
import {
  createIdempotencyKey,
  mediaContentUrl,
  mediaThumbnailUrl,
  toPaginatedResponse,
} from '@/services/api/contracts';
import { getMediaAttachment, getMediaAttachments } from '@/features/media/media.api';
import { socialApi, type ContentAuthorIdentity } from '@/features/social/social.api';
import { mapAuthorIdentity } from '@/features/social/author-identity';
import { traceFeedRuntime, traceInteractionRuntime } from '@/features/social/social.runtime-trace';
import type { FeedAudience, FeedItem, FeedPost, PostComment, SponsoredFeedItem } from './types';

interface BackendFeedItem {
  itemType?: 'ORGANIC' | 'SPONSORED';
  postId: string | null;
  authorId: string | null;
  caption: string | null;
  catalogAssetId: string | null;
  mediaIds: string[] | null;
  hashtags: string[] | null;
  publishedAt: string | null;
  editedAt?: string | null;
  likes: number | null;
  comments: number | null;
  shares: number | null;
  referenceType?: string | null;
  referenceId?: string | null;
  /**
   * C6 0.3. Le titre de l'élément associé, figé à l'écriture et projeté par
   * feed-service. Absent des projections antérieures à sa migration V11 : la
   * carte se replie alors sur le libellé du type.
   */
  referenceTitle?: string | null;
  referenceState?: string | null;
  /** T2-C 2.4 : `OUTING` ou `EVENT` ; absent d'une publication d'avant T2-C. */
  referenceSubtype?: string | null;
  linkedContent?: { type: 'PROVERB' | 'RECIPE'; id: string; title: string | null } | null;
  deliveryId?: string | null;
  campaignId?: string | null;
  sponsorId?: string | null;
  promotedEntityType?: string | null;
  promotedEntityId?: string | null;
  creative?: Record<string, unknown> | null;
  trackingToken?: string | null;
  impressionTrackingToken?: string | null;
  clickTrackingToken?: string | null;
}

interface BackendFeedPage {
  page: number;
  size: number;
  hasNext: boolean;
  items: BackendFeedItem[];
}

type OrganicBackendFeedItem = BackendFeedItem & {
  postId: string;
  authorId: string;
  mediaIds: string[];
  publishedAt: string;
};

function isOrganicFeedItem(item: BackendFeedItem): item is OrganicBackendFeedItem {
  // FeedPage can contain backend-injected sponsored rows. They intentionally
  // have no post or media fields and must not be decoded as social posts.
  return item.itemType !== 'SPONSORED'
    && typeof item.postId === 'string'
    && typeof item.authorId === 'string'
    && Array.isArray(item.mediaIds)
    && typeof item.publishedAt === 'string';
}

function isSponsoredBackendItem(item: BackendFeedItem): boolean {
  return item.itemType === 'SPONSORED' && typeof item.deliveryId === 'string';
}

function sponsoredEntityType(type: string | null | undefined): SponsoredFeedItem['promoted_entity']['type'] {
  switch (type?.toLowerCase()) {
    case 'place': return 'place';
    case 'event': return 'event';
    case 'post': return 'post';
    default: return 'partner';
  }
}

function mapSponsoredFeedItem(item: BackendFeedItem): SponsoredFeedItem {
  const creative = item.creative ?? {};
  const media = Array.isArray(creative.media) ? creative.media as SponsoredFeedItem['media'] : [];
  const promotedType = sponsoredEntityType(item.promotedEntityType);
  const promotedId = item.promotedEntityId ?? item.deliveryId!;
  return {
    item_kind: 'sponsored',
    id: item.deliveryId!,
    delivery_id: item.deliveryId!,
    campaign_id: item.campaignId ?? item.deliveryId!,
    sponsor: {
      id: item.sponsorId ?? item.campaignId ?? item.deliveryId!,
      username: item.sponsorId ?? 'annonceur',
      display_name: item.sponsorId ? 'Partenaire' : 'Annonceur',
      avatar_url: null,
      is_verified: false,
      user_type: 'partner',
    },
    media,
    caption: typeof creative.caption === 'string' ? creative.caption : null,
    cta: { label: typeof creative.ctaLabel === 'string' ? creative.ctaLabel : 'Découvrir' },
    promoted_entity: { type: promotedType, id: promotedId },
    impression_tracking_token: item.impressionTrackingToken ?? item.trackingToken ?? '',
    click_tracking_token: item.clickTrackingToken ?? item.trackingToken ?? '',
  };
}

interface BackendPost {
  id: string;
  authorId: string;
  caption: string | null;
  catalogAssetId: string | null;
  mediaIds: string[];
  publishedAt: string | null;
  createdAt: string;
  editedAt?: string | null;
  linkedContent?: { type: 'PROVERB' | 'RECIPE'; id: string; title: string | null } | null;
  referenceType?: string | null;
  referenceId?: string | null;
  /** C6c P3, X3 et L2 : ajouts de champs de content-service, jamais obligatoires. */
  referenceTitle?: string | null;
  referenceState?: string | null;
  /** T2-C 2.4 : `OUTING` ou `EVENT` ; absent d'une publication d'avant T2-C. */
  referenceSubtype?: string | null;
  pinned?: boolean;
  commentsEnabled?: boolean;
  status?: string | null;
}

interface InteractionSummary {
  likes: number;
  comments: number;
  shares: number;
  views: number;
  likedByViewer: boolean;
  favoriteByViewer: boolean;
}

interface BackendComment {
  id: string;
  authorId: string;
  body: string;
  createdAt: string;
  parentId: string | null;
  likeCount?: number;
  liked?: boolean;
}

/**
 * C5 K2. Exportee sous un nom explicite pour le harnais
 * `scripts/tests/_test_certified_badge.js` : la decision d'afficher le badge
 * vit ici, et un test qui la recopierait ne garderait rien.
 */
export const mapAuthorForTests = (authUserId: string, identity?: ContentAuthorIdentity) =>
  mapAuthor(authUserId, identity);

function mapAuthor(authUserId: string, identity?: ContentAuthorIdentity) {
  /*
   * T2-A 1.2. UNE seule résolution d'auteur, partagée avec les stories, les
   * commentaires, le profil et les notifications.
   *
   * <p>Ce corps dupliquait la règle, et les trois copies divergeaient : la
   * story repliait sur « Utilisateur 4 » — un identifiant interne — là où le fil
   * repliait sur « Profil indisponible ». La règle vit désormais dans
   * `@/features/social/author-identity`.</p>
   */
  return mapAuthorIdentity(authUserId, identity);
}

function mapComment(comment: BackendComment, identity?: ContentAuthorIdentity): PostComment {
  return {
    id: comment.id,
    author: mapAuthor(comment.authorId, identity),
    text: comment.body,
    likes_count: comment.likeCount ?? 0,
    is_liked: comment.liked ?? false,
    parent_id: comment.parentId,
    created_at: comment.createdAt,
  };
}

function fallbackMediaAttachment(id: string) {
  return {
    id,
    url: mediaContentUrl(id),
    // media-service serves a generated preview at /api/v1/media/{id}/thumbnail
    // for images as well as videos (MediaController.java:121). Pointing at it
    // optimistically costs nothing: a media whose thumbnail does not exist
    // answers 404, and both renderers already fall back on that error.
    thumbnail_url: mediaThumbnailUrl(id),
    // The feed DTO does not expose a MIME. This fallback retains the real ID
    // and lets the image renderer fail visibly instead of fabricating a URL.
    type: 'image' as const,
    width: 0,
    height: 0,
    duration_seconds: null,
  };
}

async function mapFeedItem(
  item: OrganicBackendFeedItem,
  identity?: ContentAuthorIdentity,
  interaction?: InteractionSummary,
  mediaById?: Map<string, MediaAttachment>,
): Promise<FeedPost> {
  const metadata = mediaById
    ? item.mediaIds.map((id) => mediaById.get(id))
    : await Promise.allSettled(item.mediaIds.map((id) => getMediaAttachment(id)));
  const media = mediaById
    ? item.mediaIds.map((id) => mediaById.get(id) ?? fallbackMediaAttachment(id))
    : (metadata as PromiseSettledResult<MediaAttachment>[]).map((result, index) => result.status === 'fulfilled' ? result.value : fallbackMediaAttachment(item.mediaIds[index]));
  const hasVideo = media.some((attachment) => attachment.type === 'video');
  return {
    id: item.postId,
    type: item.mediaIds.length === 0 ? 'text' : item.mediaIds.length > 1 ? 'carousel' : hasVideo ? 'video' : 'image',
    caption: item.caption,
    media,
    author: mapAuthor(item.authorId, identity),
    author_auth_user_id: item.authorId,
    author_profile_id: identity?.profileId ?? null,
    author_is_following: identity?.isFollowing ?? false,
    likes_count: interaction?.likes ?? item.likes ?? 0,
    comments_count: interaction?.comments ?? item.comments ?? 0,
    shares_count: interaction?.shares ?? item.shares ?? 0,
    is_liked: interaction?.likedByViewer ?? false,
    is_saved: interaction?.favoriteByViewer ?? false,
    place_tag: item.catalogAssetId
      ? { id: item.catalogAssetId, name: 'Lieu associé' }
      : null,
    created_at: item.publishedAt,
    edited_at: item.editedAt ?? null,
    linkedContent: item.linkedContent ?? null,
    reference_type: item.referenceType ?? null,
    reference_id: item.referenceId ?? null,
    reference_title: item.referenceTitle ?? null,
    reference_state: item.referenceState ?? null,
    // T2-C 2.4 : `OUTING` ou `EVENT`. C'est ce qui fait porter à la carte
    // « Accéder au groupe » plutôt que « Voir l'événement » pour une sortie.
    reference_subtype: item.referenceSubtype ?? null,
    media_metadata_complete: mediaById
      ? item.mediaIds.every((id) => mediaById.has(id))
      : (metadata as PromiseSettledResult<MediaAttachment>[]).every((result) => result.status === 'fulfilled'),
  };
}

export const feedApi = {
  getFeed: async (pageParam?: number, audience: FeedAudience = 'FOR_YOU') => {
    const page = Number.isInteger(pageParam) && pageParam! >= 0 ? pageParam! : 0;
    const response = await apiGet<BackendFeedPage>(`/feed?page=${page}&size=20&audience=${audience}`);
    const backendItems = response.items ?? [];
    const organicItems = backendItems.filter(isOrganicFeedItem);
    const identities = await socialApi.resolveContentAuthorIdentities(organicItems.map((item) => item.authorId));
    const identityByAuthUserId = new Map(identities.map((identity) => [identity.authUserId, identity]));
    let mediaById: Map<string, MediaAttachment> | undefined;
    try {
      mediaById = await getMediaAttachments(organicItems.flatMap((item) => item.mediaIds));
    } catch {
      // Compatibility during a rolling deployment of media-service.
      mediaById = undefined;
    }
    const interactionByPostId = new Map<string, InteractionSummary>();
    try {
      const summaries = await apiPost<(InteractionSummary & { postId: string })[]>('/interactions/posts/summaries', {
        postIds: organicItems.map((item) => item.postId),
      });
      summaries.forEach((summary) => interactionByPostId.set(String(summary.postId), summary));
    } catch {
      // Compatibility during a rolling deployment. Once interaction-service is
      // redeployed this endpoint removes the Feed's summary HTTP N+1 calls.
      await Promise.all(organicItems.map(async (item) => {
        const summary = await apiGet<InteractionSummary>(`/interactions/posts/${item.postId}/summary`).catch(() => undefined);
        if (summary) interactionByPostId.set(item.postId, summary);
      }));
    }
    const mappedItems = await Promise.all(backendItems.map(async (item): Promise<FeedItem | null> => {
      if (isSponsoredBackendItem(item)) return mapSponsoredFeedItem(item);
      if (!isOrganicFeedItem(item)) return null;
      const interaction = interactionByPostId.get(item.postId);
      const post = await mapFeedItem(item, identityByAuthUserId.get(item.authorId), interaction, mediaById);
      traceFeedRuntime('FEED_ITEM_RESOLVED', {
        flow: 'feed', postId: item.postId, postAuthorId: item.authorId,
        resolvedAuthorId: String(post.author.id),
        hasAuthor: Boolean(identityByAuthUserId.get(item.authorId)),
        mediaCount: post.media.length, likeCount: post.likes_count,
        viewerLiked: post.is_liked, commentCount: post.comments_count,
        hasActiveStory: false,
      });
      return post;
    }));
    return toPaginatedResponse(
      mappedItems.filter((item): item is FeedItem => item !== null),
      response.page,
      response.size,
      response.hasNext,
    );
  },

  likePost: (postId: EntityId) =>
    apiPut<void>(`/interactions/posts/${postId}/like`, undefined, {
      headers: { 'Idempotency-Key': createIdempotencyKey() },
    }),

  unlikePost: (postId: EntityId) =>
    apiDelete<void>(`/interactions/posts/${postId}/like`, {
      headers: { 'Idempotency-Key': createIdempotencyKey() },
    }),

  savePost: (postId: EntityId) =>
    apiPut<void>(`/interactions/posts/${postId}/favorite`, undefined, {
      headers: { 'Idempotency-Key': createIdempotencyKey() },
    }),

  unsavePost: (postId: EntityId) =>
    apiDelete<void>(`/interactions/posts/${postId}/favorite`, {
      headers: { 'Idempotency-Key': createIdempotencyKey() },
    }),

  getPost: async (postId: EntityId): Promise<{ data: FeedPost }> => {
    traceInteractionRuntime('COMMENT_LIST_REQUEST', { flow: 'comment', method: 'GET', postId: String(postId), url: `/interactions/posts/${postId}/comments` });
    const [post, summary, comments] = await Promise.all([
      apiGet<BackendPost>(`/posts/${postId}`),
      apiGet<InteractionSummary>(`/interactions/posts/${postId}/summary`),
      apiGet<BackendComment[]>(`/interactions/posts/${postId}/comments?limit=50`),
    ]);
    traceInteractionRuntime('COMMENT_LIST_RESPONSE', { flow: 'comment', method: 'GET', postId: String(postId), status: 200, count: comments.length });
    const identities = await socialApi.resolveContentAuthorIdentities([
      post.authorId,
      ...comments.map((comment) => comment.authorId),
    ]);
    const identityByAuthUserId = new Map(identities.map((identity) => [identity.authUserId, identity]));
    const feedPost = await mapFeedItem({
      postId: post.id,
      authorId: post.authorId,
      caption: post.caption,
      catalogAssetId: post.catalogAssetId,
      mediaIds: post.mediaIds,
      hashtags: [],
      publishedAt: post.publishedAt ?? post.createdAt,
      likes: summary.likes,
      comments: summary.comments,
      shares: summary.shares,
      editedAt: post.editedAt ?? null,
      linkedContent: post.linkedContent ?? null,
      referenceType: post.referenceType ?? null,
      referenceId: post.referenceId ?? null,
      referenceTitle: post.referenceTitle ?? null,
      referenceState: post.referenceState ?? null,
    }, identityByAuthUserId.get(post.authorId), summary);
    feedPost.comments = comments.map((comment) => mapComment(comment, identityByAuthUserId.get(comment.authorId)));
    // C6c P3 et X3. `GET /posts/{id}` porte l'état exact : l'écran de détail
    // n'a donc rien à deviner. Les cartes du fil, servies par feed-service,
    // laissent ces champs indéfinis — « pas encore lu », pas « faux ».
    feedPost.reference_title = post.referenceTitle ?? null;
    feedPost.reference_state = post.referenceState ?? null;
    feedPost.pinned = post.pinned;
    feedPost.comments_enabled = post.commentsEnabled;
    feedPost.status = post.status ?? null;
    return { data: feedPost };
  },

  addComment: async (postId: EntityId, body: string, parentId: EntityId | null = null): Promise<PostComment> => {
    traceInteractionRuntime(parentId ? 'COMMENT_REPLY_SUBMIT' : 'COMMENT_SUBMIT', { flow: 'comment', method: 'POST', postId: String(postId), parentCommentId: parentId ? String(parentId) : null, bodyLength: body.length });
    const created = await apiPost<BackendComment>(
      `/interactions/posts/${postId}/comments`,
      { parentId, body },
      { headers: { 'Idempotency-Key': createIdempotencyKey() } },
    );
    const [identity] = await socialApi.resolveContentAuthorIdentities([created.authorId]);
    traceInteractionRuntime(parentId ? 'COMMENT_REPLY_RESPONSE' : 'COMMENT_CREATE_RESPONSE', { flow: 'comment', method: 'POST', postId: String(postId), commentId: created.id, parentCommentId: parentId ? String(parentId) : null, status: 201 });
    return mapComment(created, identity);
  },

  likeComment: (commentId: EntityId) =>
    apiPut<{ commentId: string; likeCount: number; liked: boolean }>(`/interactions/comments/${commentId}/like`),

  unlikeComment: (commentId: EntityId) =>
    apiDelete<{ commentId: string; likeCount: number; liked: boolean }>(`/interactions/comments/${commentId}/like`),

  recordShare: (postId: EntityId) =>
    apiPost<void>(
      `/interactions/posts/${postId}/shares`,
      { channel: 'NATIVE_SHARE' },
      { headers: { 'Idempotency-Key': createIdempotencyKey() } },
    ),

  /** Called only by the full post viewer, never while rendering a profile grid. */
  recordView: (postId: EntityId) =>
    apiPost<void>(`/interactions/posts/${postId}/view`),

  /**
   * Corrige la legende d'une publication deja publiee.
   *
   * PATCH, et non le PUT de `postApi.updatePost` : ce dernier passe par
   * `updateDraft`, qui exige le statut DRAFT et reecrit aussi la visibilite,
   * les medias et les mots-dieses. Ici seul le texte change.
   */
  updatePostCaption: (postId: EntityId, caption: string) =>
    apiPatch<BackendPost>(`/posts/${postId}`, { caption }),

  /** Suppression douce, idempotente cote serveur (204 meme au second appel). */
  deletePost: (postId: EntityId) => apiDelete<void>(`/posts/${postId}`),

  /**
   * L'avis du porteur sur une publication.
   *
   * `NOT_INTERESTED` la retire de ses deux audiences, pour lui seul ;
   * `INTERESTED` ne cache rien et nourrit son affinite avec l'auteur.
   */
  sendPostFeedback: (postId: EntityId, signal: 'INTERESTED' | 'NOT_INTERESTED') =>
    apiPut<void>(`/feed/posts/${postId}/feedback`, { signal }),
};
