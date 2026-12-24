import { useQuery } from '@tanstack/react-query';
import { useAuthStore } from '@/features/auth/auth.store';
import { isServiceUnavailable } from '@/services/api/errors';
import { adventureApi } from './adventure.api';

export type AdventureAvailability = 'unknown' | 'available' | 'absent';

/**
 * recommendation-service repond-il ? (T2-B 5.2)
 *
 * <p><strong>Le constat.</strong> Le conteneur recommendation-service n'a
 * jamais ete cree en production : son profil Docker est `advanced` et les
 * deploiements se font service par service. Or c'est lui qui sert
 * `/api/v1/explore/adventure-plans`. L'application proposait donc « Creer une
 * aventure », puis l'ecran suivant echouait, et « Gerer vos plannings »
 * affichait « Chargement impossible » avec un bouton « Reessayer » qui ne
 * pouvait rien changer.</p>
 *
 * <p>Une seule sonde, mise en cache cinq minutes et partagee par tous les
 * ecrans : la premiere page des plannings. Un 503 ou une panne reseau vaut
 * « absent » — la section disparait alors proprement, sans erreur. Toute autre
 * reponse vaut « available » : un 401 ou un 403 ne dit rien sur le service.</p>
 *
 * <p>Des que recommendation-service tourne, cette sonde repond « available » et
 * tout reapparait sans changement de code.</p>
 */
export function useAdventureAvailability(): { availability: AdventureAvailability; isLoading: boolean } {
  const backendSession = useAuthStore((state) => state.sessionMode === 'backend');
  const probe = useQuery({
    queryKey: ['adventure-plans', 'availability'],
    enabled: backendSession,
    retry: false,
    staleTime: 300_000,
    gcTime: 600_000,
    queryFn: () => adventureApi.getAdventurePlans(0, 1),
  });

  if (!backendSession) return { availability: 'unknown', isLoading: false };
  if (probe.isLoading) return { availability: 'unknown', isLoading: true };
  if (probe.isError) {
    const absent = isServiceUnavailable(probe.error)
      || (probe.error as { isNetworkError?: boolean }).isNetworkError === true;
    return { availability: absent ? 'absent' : 'available', isLoading: false };
  }
  return { availability: 'available', isLoading: false };
}
