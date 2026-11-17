import { useInfiniteQuery, useMutation, useQueryClient, type InfiniteData } from '@tanstack/react-query';
import { useAuthStore } from '@/features/auth/auth.store';
import { MOCK_FEED_PAGE } from '@/features/mock/mockData';
import { feedApi } from './feed.api';
import { feedService } from './feed.service';
import { isSponsoredFeedItem, type FeedAudience, type FeedItem, type FeedPost, type OrganicFeedItem } from './types';
import type { PaginatedResponse , EntityId } from '@/types/api.types';
import { useInterestsStore } from '@/features/interests/interests.store';
import { traceInteractionRuntime } from '@/features/social/social.runtime-trace';

export const FEED_QUERY_KEY = ['feed'] as const;

/**
 * Index of the audience inside a Feed query key.
 *
 * <p>The key is built as
 * {@code [...FEED_QUERY_KEY, 'demo'|'backend', viewerId, audience, …]}, so the
 * audience always sits at position 3. Keep this in step with the `queryKey`
 * built in {@link useFeed}.</p>
 */
const AUDIENCE_KEY_INDEX = 3;

type QueryClientLike = ReturnType<typeof useQueryClient>;
type FeedCache = InfiniteData<PaginatedResponse<FeedItem>>;

/**
 * Rewrites the matching organic posts in place, across every cached page and
 * every cached audience (For You and Following), with no invalidation and no
 * refetch.
 *
 * <p>This is the single primitive behind every Feed mutation. Invalidating the
 * whole Feed replaced all of its objects, so React Native redrew every mounted
 * card and the video of the active card was remounted (cf. RAPPORT_15 D4,
 * causes 1 and 2). Pages and caches that contain no match are returned by
 * reference, so an unrelated audience is never marked as changed.</p>
 */
function updateFeedPosts(
  queryClient: QueryClientLike,
  matches: (post: OrganicFeedItem) => boolean,
  update: (post: OrganicFeedItem) => OrganicFeedItem,
): void {
  queryClient.setQueriesData<FeedCache>({ queryKey: FEED_QUERY_KEY }, (current) => {
    if (!current) return current;
    let cacheChanged = false;
    const pages = current.pages.map((page) => {
      let pageChanged = false;
      const data = page.data.map((item) => {
        if (isSponsoredFeedItem(item) || !matches(item)) return item;
        pageChanged = true;
        return update(item);
      });
      if (!pageChanged) return page;
      cacheChanged = true;
      return { ...page, data };
    });
    return cacheChanged ? { ...current, pages } : current;
  });
}

/** Identifiers cross service boundaries as strings and as numbers. */
function isPost(postId: EntityId) {
  return (post: OrganicFeedItem) => String(post.id) === String(postId);
}

/** Updates a single rendered post across For You and Following pages without
 * invalidating/refetching the active feed. */
export function incrementFeedCommentCount(queryClient: QueryClientLike, postId: EntityId, delta: number) {
  updateFeedPosts(queryClient, isPost(postId), (post) => ({
    ...post,
    comments_count: Math.max(0, post.comments_count + delta),
  }));
}

/**
 * Targeted like state for one post.
 *
 * <p>Shared by the Feed mutation and by the post detail screen, so that liking
 * from the detail screen updates the card behind it without reloading the
 * Feed. {@code likesCount} is supplied when the caller already holds the
 * authoritative count; otherwise it is derived from the cached one.</p>
 */
export function setFeedPostLikeState(
  queryClient: QueryClientLike,
  postId: EntityId,
  isLiked: boolean,
  likesCount?: number,
) {
  updateFeedPosts(queryClient, isPost(postId), (post) => ({
    ...post,
    is_liked: isLiked,
    likes_count: likesCount ?? Math.max(0, post.likes_count + (isLiked ? 1 : -1)),
  }));
}

/** Targeted saved state for one post, so it survives the next Feed refetch. */
export function setFeedPostSavedState(queryClient: QueryClientLike, postId: EntityId, isSaved: boolean) {
  updateFeedPosts(queryClient, isPost(postId), (post) => ({ ...post, is_saved: isSaved }));
}

/**
 * Nouvelle legende pour une publication, dans toutes les audiences en cache.
 *
 * <p>`edited_at` est pose en meme temps : c'est ce qui fait apparaitre
 * « Modifié » sous la carte, sans attendre le prochain chargement.</p>
 */
export function setFeedPostCaption(
  queryClient: QueryClientLike,
  postId: EntityId,
  caption: string | null,
  editedAt: string | null,
) {
  updateFeedPosts(queryClient, isPost(postId), (post) => ({ ...post, caption, edited_at: editedAt }));
}

/**
 * Retire une publication de toutes les pages en cache.
 *
 * <p>Rend un instantane de ce qui a ete retire, pour que l'appelant puisse le
 * remettre si le serveur refuse. Les pages et les caches qui ne contenaient
 * pas la publication sont rendus par reference : une audience non concernee
 * n'est jamais marquee comme modifiee, et aucune carte montee n'est
 * redessinee (contrat X1).</p>
 */
export function removeFeedPost(queryClient: QueryClientLike, postId: EntityId) {
  const snapshot = queryClient.getQueriesData<FeedCache>({ queryKey: FEED_QUERY_KEY });
  queryClient.setQueriesData<FeedCache>({ queryKey: FEED_QUERY_KEY }, (current) => {
    if (!current) return current;
    let cacheChanged = false;
    const pages = current.pages.map((page) => {
      const data = page.data.filter((item) => isSponsoredFeedItem(item) || String(item.id) !== String(postId));
      if (data.length === page.data.length) return page;
      cacheChanged = true;
      return { ...page, data };
    });
    return cacheChanged ? { ...current, pages } : current;
  });
  return snapshot;
}

/** Remet en place ce que {@link removeFeedPost} avait retire. */
export function restoreFeedPosts(
  queryClient: QueryClientLike,
  snapshot: ReturnType<typeof removeFeedPost>,
) {
  snapshot.forEach(([queryKey, data]) => queryClient.setQueryData(queryKey, data));
}

/** Targeted follow state for every cached post written by one author. */
export function setFeedAuthorFollowState(queryClient: QueryClientLike, profileId: EntityId, isFollowing: boolean) {
  updateFeedPosts(
    queryClient,
    (post) => post.author_profile_id !== null
      && post.author_profile_id !== undefined
      && String(post.author_profile_id) === String(profileId),
    (post) => ({ ...post, author_is_following: isFollowing }),
  );
}

/**
 * Following is the only audience whose *membership* changes when the viewer
 * follows or unfollows an author, so it is the only one invalidated.
 *
 * <p>No {@code refetchType} is passed on purpose: the default already refetches
 * observed queries only, so a Following page that is not on screen is just
 * marked stale and reloads the next time it is mounted.</p>
 */
export function invalidateFollowingFeed(queryClient: QueryClientLike) {
  return queryClient.invalidateQueries({
    predicate: (query) => query.queryKey[0] === FEED_QUERY_KEY[0]
      && query.queryKey[AUDIENCE_KEY_INDEX] === 'FOLLOWING',
  });
}

export function useFeed(audience: FeedAudience = 'FOR_YOU', enabled = true) {
  const { sessionMode, isAuthenticated, isHydrated, user } = useAuthStore();
  const isDemo = sessionMode?.startsWith('demo-') ?? false;
  const selectedInterestIds = useInterestsStore((state) => state.selectedInterestIds);
  const canLoad = enabled && isHydrated && isAuthenticated;

  return useInfiniteQuery({
    // The backend currently accepts only page and size. Interest/region values
    // remain limited to explicitly selected demo sessions and are not presented
    // as production personalization.
    queryKey: [...FEED_QUERY_KEY, isDemo ? 'demo' : 'backend', String(user?.id ?? 'anonymous'), audience, ...(isDemo ? [selectedInterestIds.join(',')] : [])],
    queryFn: ({ pageParam }) =>
      isDemo
        ? Promise.resolve(personalizeMockFeed(selectedInterestIds))
        : feedApi.getFeed(pageParam, audience),
    initialPageParam: 0,
    enabled: canLoad,
    getNextPageParam: (lastPage: PaginatedResponse<FeedItem>) => {
      if (lastPage.links.next) {
        const next = Number(lastPage.links.next);
        if (Number.isInteger(next) && next > lastPage.meta.current_page) return next;
      }
      return lastPage.meta.current_page < lastPage.meta.last_page
        ? lastPage.meta.current_page + 1
        : undefined;
    },
  });
}

const MOCK_POST_INTERESTS: Record<string, string[]> = {
  101: ['voyage', 'nature', 'photographie', 'sorties'],
  102: ['gastronomie', 'sorties', 'photographie'],
  103: ['culture', 'art', 'mode', 'histoire'],
  104: ['culture', 'histoire', 'langues'],
  105: ['gastronomie', 'culture'],
  106: ['culture', 'art', 'histoire'],
  107: ['culture', 'langues', 'education'],
};

function personalizeMockFeed(selectedInterestIds: string[]): PaginatedResponse<FeedItem> {
  const score = (post: FeedPost) =>
    (MOCK_POST_INTERESTS[String(post.id)] ?? []).filter((interest) => selectedInterestIds.includes(interest)).length;

  return {
    ...MOCK_FEED_PAGE,
    data: [...MOCK_FEED_PAGE.data].sort((left, right) => score(right) - score(left)),
    meta: { ...MOCK_FEED_PAGE.meta, total: MOCK_FEED_PAGE.data.length },
  };
}

export function useLikePost() {
  const queryClient = useQueryClient();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const viewerId = useAuthStore((state) => state.user?.id ?? null);

  return useMutation({
    mutationFn: ({ postId, isLiked }: { postId: EntityId; isLiked: boolean }) =>
      isDemo ? Promise.resolve() : feedService.toggleLike(postId, isLiked),

    // Optimistic update
    onMutate: async ({ postId, isLiked }) => {
      const current = queryClient.getQueriesData<FeedCache>({ queryKey: FEED_QUERY_KEY })
        .flatMap(([, data]) => data?.pages.flatMap((page) => page.data) ?? [])
        .find((item): item is FeedPost => !isSponsoredFeedItem(item) && String(item.id) === String(postId));
      traceInteractionRuntime('LIKE_REQUEST', { flow: 'like', postId: String(postId), viewerUserId: viewerId, beforeViewerLiked: isLiked, beforeCount: current?.likes_count ?? 0, afterCount: Math.max(0, (current?.likes_count ?? 0) + (isLiked ? -1 : 1)) });
      // An in-flight page fetch would otherwise land after the optimistic
      // write and silently restore the server's previous like state.
      await queryClient.cancelQueries({ queryKey: FEED_QUERY_KEY });
      const previous = queryClient.getQueriesData<FeedCache>({ queryKey: FEED_QUERY_KEY });

      setFeedPostLikeState(queryClient, postId, !isLiked);

      traceInteractionRuntime('LIKE_LOCAL_APPLY', { flow: 'like', postId: String(postId), viewerUserId: viewerId, afterViewerLiked: !isLiked });

      return { previous };
    },

    onError: (_err, _vars, context) => {
      context?.previous.forEach(([queryKey, data]) => queryClient.setQueryData(queryKey, data));
      traceInteractionRuntime('LIKE_ROLLBACK', { flow: 'like', postId: String(_vars.postId), viewerUserId: viewerId });
    },
    // No invalidation: `onMutate` already wrote the authoritative state for the
    // only post that changed. Reloading the Feed here replaced every object of
    // every page and redrew the whole list for a single heart (RAPPORT_15 D4,
    // cause 1). A pull-to-refresh remains the way to reconcile with the server.
    onSuccess: (_result, variables) => {
      traceInteractionRuntime('LIKE_RESPONSE', { flow: 'like', postId: String(variables.postId), viewerUserId: viewerId, status: 204 });
    },
  });
}
