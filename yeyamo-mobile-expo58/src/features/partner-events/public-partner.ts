import { useQuery } from '@tanstack/react-query';
import { apiGet } from '@/services/api/client';

/** `PublicPartnerResponse` (partner-service) : ce qu'un explorateur peut voir. */
export interface PublicPartner {
  id: string;
  name: string;
  businessType?: string | null;
  websiteUrl?: string | null;
  description?: string | null;
}

export const publicPartnerKeys = {
  detail: (partnerId: string) => ['public-partner', partnerId] as const,
};

/**
 * Le partenaire qui organise un événement, pour l'afficher sur sa page publique.
 *
 * <p>Un échec ne doit rien casser : la page reste lisible sans le nom de
 * l'organisateur, donc aucune relance et aucune erreur affichée.</p>
 */
export function usePublicPartner(partnerId: string | null | undefined) {
  return useQuery<PublicPartner>({
    queryKey: publicPartnerKeys.detail(partnerId ?? 'none'),
    queryFn: () => apiGet<PublicPartner>(`/partners/${partnerId}`),
    enabled: Boolean(partnerId),
    staleTime: 10 * 60 * 1000,
    retry: false,
  });
}
