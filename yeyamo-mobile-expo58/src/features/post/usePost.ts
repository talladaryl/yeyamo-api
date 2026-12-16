import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useAuthStore } from '@/features/auth/auth.store';
import { MOCK_FEED_POSTS } from '@/features/mock/mockData';
import { feedApi } from '../feed/feed.api';
import { postApi, type OwnPostState } from './post.api';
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

/**
 * La publication qu'une story remet en avant, si elle est encore lisible
 * (C6c P4).
 *
 * <p>`retry: false` : un 404 est une réponse, pas une panne. La visionneuse
 * n'affiche « Voir la publication » que lorsque cette lecture a réussi, donc une
 * publication supprimée ou archivée laisse la story visible sans étiquette.</p>
 */
export function useSharedPost(postId: EntityId | null | undefined) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useQuery({
    queryKey: ['shared-post', String(postId ?? '')],
    queryFn: () => postApi.publicPost(postId!),
    enabled: !isDemo && Boolean(postId) && String(postId).length > 0,
    staleTime: 1000 * 60,
    retry: false,
  });
}

/** Clé de cache de l'état d'une de ses publications (C6c P1). */
export function ownPostStateKey(postId: EntityId | null | undefined) {
  return ['own-post-state', String(postId ?? '')] as const;
}

/**
 * L'état exact d'une de ses propres publications (C6c P1).
 *
 * <p>Lu seulement quand le menu « ⋯ » s'ouvre : la carte du fil ne porte ni
 * l'épingle ni l'état des commentaires, feed-service servant sa propre
 * projection. Tant que la réponse n'est pas là, les deux options concernées
 * restent inactives plutôt que de montrer un libellé deviné.</p>
 */
export function useOwnPostState(postId: EntityId | null) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useQuery({
    queryKey: ownPostStateKey(postId),
    queryFn: () => postApi.myPost(postId!),
    enabled: !isDemo && Boolean(postId) && String(postId).length > 0,
    staleTime: 1000 * 30,
    retry: false,
  });
}

/**
 * Les actions de l'auteur sur sa publication (C6c P1, P3, P4 et X3).
 *
 * <p>Toutes les règles sont au serveur : la limite de trois épingles, la
 * propriété, l'état des commentaires. Ces mutations ne font que l'appeler et
 * rafraîchir ce que l'écran montre.</p>
 */
export function useOwnPostActions() {
  const queryClient = useQueryClient();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);

  /** Réécrit l'état connu et réinvalide ce qui l'affiche. */
  const settle = (state: OwnPostState) => {
    queryClient.setQueryData(ownPostStateKey(state.id), state);
    void queryClient.invalidateQueries({ queryKey: ['post'] });
    void queryClient.invalidateQueries({ queryKey: ['profile'] });
  };

  const pin = useMutation({
    mutationFn: ({ postId, pinned }: { postId: EntityId; pinned: boolean }) =>
      isDemo
        ? Promise.resolve({ id: String(postId), status: 'PUBLISHED', pinned, mediaIds: [], caption: null } satisfies OwnPostState)
        : (pinned ? postApi.pin(postId) : postApi.unpin(postId)),
    onSuccess: settle,
  });

  const setComments = useMutation({
    mutationFn: ({ postId, enabled }: { postId: EntityId; enabled: boolean }) =>
      isDemo
        ? Promise.resolve({ id: String(postId), status: 'PUBLISHED', commentsEnabled: enabled, mediaIds: [], caption: null } satisfies OwnPostState)
        : postApi.setCommentsEnabled(postId, enabled),
    onSuccess: settle,
  });

  const archive = useMutation({
    mutationFn: ({ postId, archived }: { postId: EntityId; archived: boolean }) =>
      isDemo
        ? Promise.resolve({ id: String(postId), status: archived ? 'ARCHIVED' : 'PUBLISHED', mediaIds: [], caption: null } satisfies OwnPostState)
        : (archived ? postApi.archive(postId) : postApi.unarchive(postId)),
    onSuccess: (state, variables) => {
      settle(state);
      // Archiver retire la carte du fil tout de suite ; désarchiver la laisse
      // revenir par la projection, donc on recharge le fil.
      if (variables.archived) removeFeedPost(queryClient, variables.postId);
      else void queryClient.invalidateQueries({ queryKey: FEED_QUERY_KEY });
    },
  });

  return { pin, setComments, archive };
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
      /*
       * C6c P2. La grille du profil lisait encore la publication supprimée : le
       * retrait ciblé ne couvrait que le cache du fil. Les deux caches du profil
       * — ses publications et celles vues depuis un profil public — sont donc
       * réinvalidés, et la page de détail avec eux.
       */
      void queryClient.invalidateQueries({ queryKey: ['profile'] });
      void queryClient.invalidateQueries({ queryKey: ['post'] });
    },
  });
}
