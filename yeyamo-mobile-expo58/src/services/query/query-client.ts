import { QueryClient } from '@tanstack/react-query';
import { SESSION_CLOSED_CODE } from '@/services/api/session-closed';

/**
 * F6.4 b. Une requête refusée parce que la session est fermée n'est JAMAIS
 * relancée.
 *
 * <p>C'est la seconde moitié de la correction, et c'est celle qui explique la
 * cadence du journal du 29/12 : la porte refusait bien les trois requêtes du
 * profil, mais l'échec remontait comme n'importe quel autre, donc les deux
 * tentatives par défaut les relançaient — une requête toutes les 1 à 3
 * secondes, chacune refusée, chacune tracée.</p>
 *
 * <p>La condition `enabled` posée sur les requêtes de compte suffirait pour
 * celles-là. Cette règle-ci est le filet : elle vaut pour TOUTE requête, y
 * compris une future que l'on aurait oublié de garder. Un refus de session
 * n'est pas une panne réseau — le relancer ne peut rien changer.</p>
 */
function retryUnlessSessionClosed(failureCount: number, error: unknown): boolean {
  const code = (error as { code?: unknown } | null)?.code;
  if (code === SESSION_CLOSED_CODE) return false;
  return failureCount < 2;
}

/**
 * Le client React Query de l'application, en un seul exemplaire.
 *
 * <p>Il vivait dans {@code src/app/_layout.tsx}, ce qui le rendait
 * inatteignable depuis le service d'authentification. La suppression de compte
 * a besoin de le vider : voir {@code authService.clearLocalSession}.</p>
 *
 * <p>Ce module ne tire de l'application qu'une chaîne de caractères, servie par
 * un module sans dépendance : aucun cycle d'importation ne peut apparaître.</p>
 */
export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: retryUnlessSessionClosed,
      staleTime: 1000 * 60 * 2, // 2 min
      gcTime: 1000 * 60 * 10,   // 10 min
    },
    mutations: { networkMode: 'always' },
  },
});

export default queryClient;
