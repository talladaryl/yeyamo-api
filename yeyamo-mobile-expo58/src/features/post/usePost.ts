import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useAuthStore } from '@/features/auth/auth.store';
import { MOCK_FEED_POSTS } from '@/features/mock/mockData';
import { feedApi } from '../feed/feed.api';
import { postApi } from './post.api';
import type { CreatePostPayload } from './types';
import { FEED_QUERY_KEY, removeFeedPost } from '../feed/useFeed';
import type { EntityId } from '@/types/api.types';
import { traceProfileRuntime } from '@/features/social/social.runtime-trace';

export function usePostDetail(postId: EntityId) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const viewerId = useAuthStore((state) => state.user?.id);
  return useQuery({
    queryKey: ['post', isDemo ? 'demo' : 'backend', String(viewerId ?? 'anonymous'), postId],
    queryFn: () =>
      isDemo
        ? Promise.resolve({
            data: MOCK_FEED_POSTS.find((post) => String(post.id) === String(postId)) ?? MOCK_FEED_POSTS[0],
          })
        : feedApi.getPost(postId),
    select: (res) => res.data,
    // The comments sheet is mounted before a post is chosen; an empty id must
    // never reach GET /posts/.
    enabled: Boolean(postId) && String(postId).length > 0,
  });
}

export function useCreatePost() {
  const queryClient = useQueryClient();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useMutation({
    mutationFn: ({ payload, idempotencyKey }: { payload: CreatePostPayload; idempotencyKey: string }) =>
      isDemo
        ? Promise.resolve({ data: { id: Date.now() } })
        : postApi.createPost(payload, idempotencyKey),
    onSuccess: (result) => {
      queryClient.invalidateQueries({ queryKey: FEED_QUERY_KEY });
      queryClient.invalidateQueries({ queryKey: ['profile', 'backend'] });
      traceProfileRuntime('PROFILE_CACHE_INVALIDATED', { flow: 'post', postId: String(result.data.id), resource: 'posts-and-stats' });
    },
  });
}

/**
 * Cree le brouillon seul (R1).
 *
 * <p>Separee de la publication pour que « Reessayer » reprenne a l'etape qui a
 * echoue. Rejouer la meme cle rend le brouillon deja cree, cote serveur.</p>
 */
export function useCreateDraft() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useMutation({
    mutationFn: ({ payload, idempotencyKey }: { payload: CreatePostPayload; idempotencyKey: string }) =>
      isDemo
        ? Promise.resolve(`demo-draft-${Date.now()}`)
        : postApi.createDraft(payload, idempotencyKey),
  });
}

/** Publie un brouillon deja cree (R1). Idempotent cote serveur. */
export function usePublishDraft() {
  const queryClient = useQueryClient();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useMutation({
    mutationFn: (draftId: string) =>
      isDemo ? Promise.resolve({ data: { id: draftId } }) : postApi.publishDraft(draftId),
    onSuccess: (result) => {
      queryClient.invalidateQueries({ queryKey: FEED_QUERY_KEY });
      queryClient.invalidateQueries({ queryKey: ['profile', 'backend'] });
      traceProfileRuntime('PROFILE_CACHE_INVALIDATED', { flow: 'post', postId: String(result.data.id), resource: 'posts-and-stats' });
    },
  });
}

export function useUploadMedia() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useMutation({
    mutationFn: ({ formData, onProgress, timeoutMs }: { formData: FormData; onProgress?: (ratio: number) => void; timeoutMs?: number }) =>
      isDemo
        ? Promise.resolve({
            data: {
              id: Date.now(),
              url: 'https://images.unsplash.com/photo-1507525428034-b723cf961d3e?w=1080',
              type: 'image' as const,
            },
          })
        : postApi.uploadMedia(formData, onProgress, timeoutMs),
  });
}

export function useDeletePost() {
  const queryClient = useQueryClient();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useMutation({
    mutationFn: (postId: EntityId) =>
      isDemo ? Promise.resolve() : postApi.deletePost(postId),
    // Retrait cible, et non invalidation complete : recharger tout le Feed
    // remplacait chaque objet de chaque page et faisait redessiner toutes les
    // cartes montees, dont la video active, pour une seule suppression
    // (contrat X1).
    onSuccess: (_result, postId) => {
      removeFeedPost(queryClient, postId);
    },
  });
}
