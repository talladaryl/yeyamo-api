import { useMemo } from 'react';
import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useAuthStore } from '@/features/auth/auth.store';
import { MOCK_STORIES } from '@/features/mock/mockData';
import type { EntityId } from '@/types/api.types';
import { socialApi } from '@/features/social/social.api';
import { storyApi, type CreateStoryPayload } from './story.api';
import type { Story } from './types';
import { traceStoryRuntime } from '@/features/social/social.runtime-trace';

export const STORIES_QUERY_KEY = ['stories'] as const;
type StoriesResponse = { data: Story[] };

function storyCacheKey(isDemo: boolean, viewerId?: string | number) {
  return [...STORIES_QUERY_KEY, isDemo ? 'demo' : 'backend', String(viewerId ?? 'anonymous')] as const;
}

/**
 * Les comptes mis en sourdine, pour en écarter les stories (C6b-2 S3).
 *
 * <p>La sourdine de user-service masque déjà les publications dans le fil
 * (feed-service lit `MutedAuthorEntity`), mais rien ne filtrait les stories :
 * content-service ne connaît pas le graphe social. Plutôt que d'ajouter un
 * appel interne par liste de stories, l'anneau applique ici la liste existante
 * — une requête, mise en cache cinq minutes, partagée par tous les écrans.</p>
 */
export function useMutedProfileIds() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const isHydrated = useAuthStore((state) => state.isHydrated);
  const isAuthenticated = useAuthStore((state) => state.isAuthenticated);

  return useQuery({
    queryKey: ['social', isDemo ? 'demo' : 'backend', 'muted-ids'],
    queryFn: async () => {
      if (isDemo) return [] as string[];
      try {
        return (await socialApi.getMutedUsers()).map((user) => String(user.id));
      } catch {
        // Une sourdine qu'on ne peut pas lire ne doit pas vider l'anneau :
        // mieux vaut tout montrer que rien.
        return [] as string[];
      }
    },
    staleTime: 1000 * 60 * 5,
    enabled: isHydrated && isAuthenticated,
  });
}

export function useStories() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const isHydrated = useAuthStore((state) => state.isHydrated);
  const isAuthenticated = useAuthStore((state) => state.isAuthenticated);
  const viewerId = useAuthStore((state) => state.user?.id);
  const { data: mutedIds } = useMutedProfileIds();
  const muted = useMemo(() => new Set(mutedIds ?? []), [mutedIds]);

  return useQuery({
    queryKey: storyCacheKey(isDemo, viewerId),
    queryFn: () => isDemo ? Promise.resolve({ data: MOCK_STORIES }) : storyApi.getStories(),
    // C6b-2 S3. Les stories d'un compte en sourdine sortent de l'anneau.
    select: (res) => res.data.filter((story) => !muted.has(String(story.author.id))),
    staleTime: 1000 * 60 * 5,
    enabled: isHydrated && isAuthenticated,
  });
}

export function useStoryDetail(storyId: EntityId) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const isHydrated = useAuthStore((state) => state.isHydrated);
  const isAuthenticated = useAuthStore((state) => state.isAuthenticated);
  const viewerId = useAuthStore((state) => state.user?.id);

  return useQuery({
    queryKey: ['story', isDemo ? 'demo' : 'backend', String(viewerId ?? 'anonymous'), storyId],
    queryFn: () => isDemo
      ? Promise.resolve({ data: MOCK_STORIES.find((story) => String(story.id) === String(storyId)) ?? MOCK_STORIES[0] })
      : storyApi.getStory(storyId),
    select: (res) => res.data,
    enabled: Boolean(storyId) && isHydrated && isAuthenticated,
  });
}

export function useMarkStoryViewed() {
  const queryClient = useQueryClient();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);

  return useMutation({
    mutationFn: (storyId: EntityId) => isDemo ? Promise.resolve() : storyApi.markViewed({ story_id: storyId }),
    onSuccess: (_, storyId) => {
      queryClient.setQueriesData<StoriesResponse>({ queryKey: STORIES_QUERY_KEY }, (response) => response
        ? { data: response.data.map((story) => String(story.id) === String(storyId) ? { ...story, viewed: true } : story) }
        : response,
      );
    },
  });
}

/**
 * Supprime une story et la retire des caches, sans rechargement (C6b-2 S1).
 *
 * <p>L'anneau et la grille du profil lisent le meme cache `STORIES_QUERY_KEY` :
 * retirer la ligne suffit a la faire disparaitre des deux, immediatement.</p>
 */
export function useDeleteStory() {
  const queryClient = useQueryClient();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);

  return useMutation({
    mutationFn: (storyId: EntityId) => isDemo ? Promise.resolve() : storyApi.remove(storyId),
    onSuccess: (_, storyId) => {
      queryClient.setQueriesData<StoriesResponse>({ queryKey: STORIES_QUERY_KEY }, (response) => response
        ? { data: response.data.filter((story) => String(story.id) !== String(storyId)) }
        : response);
      queryClient.removeQueries({ queryKey: ['story-viewers'], exact: false });
      traceStoryRuntime('STORY_DELETED', { flow: 'story', storyId: String(storyId) });
    },
  });
}

export function useCreateStory() {
  const queryClient = useQueryClient();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const viewerId = useAuthStore((state) => state.user?.id);

  return useMutation({
    mutationFn: (payload: CreateStoryPayload) => isDemo
      ? Promise.resolve({
          data: {
            ...MOCK_STORIES[0],
            id: `demo-story-${Date.now()}`,
            media: { ...MOCK_STORIES[0].media, id: payload.mediaId },
            text: payload.caption,
            caption_style: payload.captionStyle,
            duration_seconds: payload.durationSeconds,
            created_at: new Date().toISOString(),
            expires_at: new Date(Date.now() + 24 * 60 * 60 * 1000).toISOString(),
            viewed: false,
          } satisfies Story,
        })
      : storyApi.createStory(payload),
    onSuccess: ({ data: createdStory }) => {
      // `select` affects observers only: React Query still stores { data }.
      // Treating this cache entry as Story[] threw after a successful POST and
      // made the editor wrongly report that publishing had failed.
      const merge = (response: StoriesResponse | undefined): StoriesResponse => {
        const current = response?.data ?? [];
        return {
          data: current.some((story) => String(story.id) === String(createdStory.id))
            ? current
            : [...current, createdStory],
        };
      };
      queryClient.setQueryData<StoriesResponse>(storyCacheKey(isDemo, viewerId), merge);
      queryClient.setQueriesData<StoriesResponse>({ queryKey: STORIES_QUERY_KEY }, merge);
      traceStoryRuntime('STORY_PERSISTENCE_CONFIRMED', {
        flow: 'story', storyId: String(createdStory.id), viewerAuthUserId: String(viewerId ?? 'anonymous'),
        createdAt: createdStory.created_at, expectedExpiresAt: createdStory.expires_at,
      });
      traceStoryRuntime('STORY_CACHE_INVALIDATE', { flow: 'story', storyId: String(createdStory.id) });
      // Creation is confirmed by POST. Reconciliation failure must not turn a
      // successful mutateAsync call into a false publication error.
      void queryClient.invalidateQueries({ queryKey: STORIES_QUERY_KEY, refetchType: 'active' })
        .then(() => traceStoryRuntime('STORY_POST_CREATE_REFETCH', { flow: 'story', storyId: String(createdStory.id) }))
        .catch((error: unknown) => traceStoryRuntime('STORY_POST_CREATE_REFETCH_ERROR', {
          flow: 'story', storyId: String(createdStory.id), errorType: error instanceof Error ? error.name : 'UnknownError',
        }));
    },
  });
}

/**
 * Qui a vu ma story (C5 K4).
 *
 * <p>Paginee par curseur, et jamais activee pour la story d'un autre : la route
 * repond 403, et une requete qu'on sait refusee n'a pas a etre envoyee.</p>
 */
export function useStoryViewers(storyId: EntityId | undefined, enabled: boolean) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const isHydrated = useAuthStore((state) => state.isHydrated);
  const isAuthenticated = useAuthStore((state) => state.isAuthenticated);

  return useInfiniteQuery({
    queryKey: ['story-viewers', isDemo ? 'demo' : 'backend', String(storyId ?? '')],
    queryFn: ({ pageParam }) => isDemo
      ? Promise.resolve({ viewers: [], nextCursor: null, totalCount: 0 })
      : storyApi.getViewers(storyId as EntityId, pageParam),
    initialPageParam: null as string | null,
    getNextPageParam: (lastPage) => lastPage.nextCursor ?? undefined,
    enabled: Boolean(storyId) && enabled && isHydrated && isAuthenticated,
    staleTime: 1000 * 30,
  });
}
