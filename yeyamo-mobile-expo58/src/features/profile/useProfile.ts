// Hooks personnalisés pour le profil utilisateur
import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toSpringPage } from '@/services/api/contracts';
import { useAuthStore } from '@/features/auth/auth.store';
import { useAccountQueriesEnabled } from '@/features/auth/account-queries';
import { fetchAuthorPostCount, fetchLikesReceived, profileApi } from './profile.api';
import { MOCK_USER_PUBLICATIONS, MOCK_USER_FAVORITES, MOCK_USER_EVENTS, MOCK_USER_RESERVATIONS, MOCK_USER_REVIEWS } from './mockData';

function profileKey(mode: 'demo' | 'backend', viewerId: string | number | null | undefined, resource: string) {
  return ['profile', mode, String(viewerId ?? 'anonymous'), resource] as const;
}

/** Vrai pour une publication rangée dans les archives (C6c X3). */
export function isArchivedPublication(publication: { status?: string | null }): boolean {
  return publication.status === 'ARCHIVED';
}

/**
 * Les publications du profil : tout sauf les archives (C6c X3).
 *
 * <p>`GET /posts/me` rend aussi les publications archivées — c'est voulu, leur
 * auteur doit pouvoir les retrouver. La grille du profil, elle, ne doit pas les
 * montrer : une publication archivée a quitté le profil public et le fil. Elles
 * sont donc écartées ici, et `useUserArchivedPublications` les sert à l'écran
 * « Archives », à partir de la MÊME requête — une seule lecture réseau.</p>
 */
export function useUserPublications() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const userId = useAuthStore((state) => state.user?.id);
  const accountQueries = useAccountQueriesEnabled();
  return useQuery({
    queryKey: profileKey(isDemo ? 'demo' : 'backend', userId, 'posts'),
    queryFn: () =>
      isDemo ? Promise.resolve(MOCK_USER_PUBLICATIONS) : profileApi.getUserPublications(),
    select: (publications) => publications.filter((publication) => !isArchivedPublication(publication)),
    enabled: accountQueries,
    staleTime: 1000 * 60 * 5,
    placeholderData: isDemo ? MOCK_USER_PUBLICATIONS : undefined,
  });
}

/** Les archives de son propre profil (C6c X3), depuis la même requête. */
export function useUserArchivedPublications() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const userId = useAuthStore((state) => state.user?.id);
  const accountQueries = useAccountQueriesEnabled();
  return useQuery({
    queryKey: profileKey(isDemo ? 'demo' : 'backend', userId, 'posts'),
    queryFn: () =>
      isDemo ? Promise.resolve(MOCK_USER_PUBLICATIONS) : profileApi.getUserPublications(),
    select: (publications) => publications.filter(isArchivedPublication),
    enabled: accountQueries,
    staleTime: 1000 * 60 * 5,
  });
}

/**
 * Hook pour récupérer les lieux favoris de l'utilisateur
 */
export function useUserFavorites() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const userId = useAuthStore((state) => state.user?.id);
  const accountQueries = useAccountQueriesEnabled();
  return useQuery({
    queryKey: ['profile', isDemo ? 'demo' : 'backend', 'favorites', String(userId ?? 'anonymous')],
    queryFn: () =>
      isDemo ? Promise.resolve(MOCK_USER_FAVORITES) : profileApi.getUserFavorites(),
    staleTime: 1000 * 60 * 5,
    enabled: accountQueries,
    placeholderData: isDemo ? MOCK_USER_FAVORITES : undefined,
  });
}

/**
 * Hook pour récupérer les événements de l'utilisateur
 */
export function useUserEvents() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const userId = useAuthStore((state) => state.user?.id);
  const accountQueries = useAccountQueriesEnabled();
  return useQuery({
    queryKey: ['profile', isDemo ? 'demo' : 'backend', 'events', String(userId ?? 'anonymous')],
    queryFn: () =>
      isDemo ? Promise.resolve(MOCK_USER_EVENTS) : profileApi.getUserEvents(),
    staleTime: 1000 * 60 * 5,
    enabled: accountQueries,
    placeholderData: isDemo ? MOCK_USER_EVENTS : undefined,
  });
}

/**
 * Hook pour récupérer les réservations de l'utilisateur
 */
export function useUserReservations() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const userId = useAuthStore((state) => state.user?.id);
  const accountQueries = useAccountQueriesEnabled();
  return useInfiniteQuery({
    queryKey: ['reservations', isDemo ? 'demo' : 'backend', String(userId ?? 'anonymous')],
    initialPageParam: 0,
    queryFn: ({ pageParam }) =>
      isDemo
        ? Promise.resolve(toSpringPage(MOCK_USER_RESERVATIONS, Number(pageParam), 20))
        : profileApi.getUserReservations(Number(pageParam), 20),
    getNextPageParam: (lastPage) => lastPage.last ? undefined : lastPage.number + 1,
    staleTime: 1000 * 60 * 5,
    enabled: accountQueries,
  });
}

export function useCancelUserReservation() {
  const queryClient = useQueryClient();
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useMutation({
    mutationFn: ({ id, reason, idempotencyKey }: { id: string; reason: string; idempotencyKey: string }) => {
      if (isDemo) return Promise.reject(new Error('L’annulation de réservation n’est pas disponible en mode démo.'));
      return profileApi.cancelUserReservation(id, reason, idempotencyKey);
    },
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['reservations', 'backend'] }),
  });
}

/**
 * Hook pour récupérer les avis de l'utilisateur
 */
export function useUserReviews() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const userId = useAuthStore((state) => state.user?.id);
  const accountQueries = useAccountQueriesEnabled();
  return useQuery({
    queryKey: ['profile', isDemo ? 'demo' : 'backend', 'reviews', String(userId ?? 'anonymous')],
    queryFn: () =>
      isDemo ? Promise.resolve(MOCK_USER_REVIEWS) : profileApi.getUserReviews(),
    staleTime: 1000 * 60 * 5,
    enabled: accountQueries,
    placeholderData: isDemo ? MOCK_USER_REVIEWS : undefined,
  });
}

/**
 * Hook pour récupérer les statistiques du profil
 */
export function useProfileStats() {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const userId = useAuthStore((state) => state.user?.id);
  const accountQueries = useAccountQueriesEnabled();
  return useQuery({
    queryKey: profileKey(isDemo ? 'demo' : 'backend', userId, 'stats'),
    queryFn: () =>
      isDemo
        ? Promise.resolve({
            publications_count: 128,
            followers_count: 2300,
            following_count: 340,
            // P4 : la démonstration montre la statistique telle qu'elle s'affiche.
            likes_received_count: 1240,
          })
        : profileApi.getProfileStats(),
    staleTime: 1000 * 60 * 2,
    enabled: accountQueries,
    placeholderData: isDemo ? {
      publications_count: 128,
      followers_count: 2300,
      following_count: 340,
      likes_received_count: 1240,
    } : undefined,
  });
}

/** The private Likes tab is deliberately fetched only for its owner. */
export function useUserLikedPublications(enabled = true) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const userId = useAuthStore((state) => state.user?.id);
  return useQuery({
    queryKey: profileKey(isDemo ? 'demo' : 'backend', userId, 'likes'),
    queryFn: () => isDemo ? Promise.resolve([]) : profileApi.getLikedPublications(),
    enabled: enabled && Boolean(userId),
    staleTime: 1000 * 60 * 2,
  });
}

/** Saved posts are private and fetched only for the authenticated owner. */
export function useUserSavedPublications(enabled = true) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const userId = useAuthStore((state) => state.user?.id);
  return useQuery({
    queryKey: profileKey(isDemo ? 'demo' : 'backend', userId, 'saved-posts'),
    queryFn: () => isDemo ? Promise.resolve([]) : profileApi.getSavedPublications(),
    enabled: enabled && Boolean(userId),
    staleTime: 1000 * 60 * 2,
  });
}

export function usePublicProfilePublications(authorId: string | undefined) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const viewerId = useAuthStore((state) => state.user?.id);
  return useQuery({
    queryKey: ['profile', isDemo ? 'demo' : 'backend', String(viewerId ?? 'anonymous'), 'public-posts', String(authorId ?? '')],
    queryFn: () => isDemo ? Promise.resolve(MOCK_USER_PUBLICATIONS) : profileApi.getPublicationsByAuthor(authorId!),
    enabled: isDemo || Boolean(authorId),
    staleTime: 1000 * 60 * 2,
  });
}

/**
 * Les deux compteurs qui manquaient aux profils — G3 R55.
 *
 * <p>Le même crochet pour les DEUX écrans : son propre profil et le profil
 * public. C'est ce qui garantit que les quatre compteurs disent la même chose
 * des deux côtés, au lieu de deux chemins qui divergent.</p>
 *
 * <p>Les deux appels partent ENSEMBLE : ils ne dépendent pas l'un de l'autre, et
 * les enchaîner doublerait l'attente sur un réseau mobile. Un échec rend `null`,
 * jamais zéro — l'écran affiche alors « — ».</p>
 *
 * <p>Désactivé sans identifiant : un profil pas encore chargé ne doit pas
 * déclencher deux requêtes sur « undefined ».</p>
 */
export function useProfileCounters(authUserId: string | number | null | undefined) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const id = authUserId ? String(authUserId) : null;
  return useQuery({
    queryKey: ['profile', isDemo ? 'demo' : 'backend', 'counters', String(id ?? 'anonymous')],
    enabled: Boolean(id) && !isDemo,
    staleTime: 1000 * 60,
    queryFn: async () => {
      const [publications, likesReceived] = await Promise.all([
        fetchAuthorPostCount(id as string),
        fetchLikesReceived(id as string),
      ]);
      return { publications, likesReceived };
    },
  });
}
