import { QueryClient } from '@tanstack/react-query';

/**
 * Le client React Query de l'application, en un seul exemplaire.
 *
 * <p>Il vivait dans {@code src/app/_layout.tsx}, ce qui le rendait
 * inatteignable depuis le service d'authentification. La suppression de compte
 * a besoin de le vider : voir {@code authService.clearLocalSession}.</p>
 *
 * <p>Ce module n'importe rien de l'application, pour qu'aucun cycle
 * d'importation n'apparaisse.</p>
 */
export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 2,
      staleTime: 1000 * 60 * 2, // 2 min
      gcTime: 1000 * 60 * 10,   // 10 min
    },
    mutations: { networkMode: 'always' },
  },
});

export default queryClient;
