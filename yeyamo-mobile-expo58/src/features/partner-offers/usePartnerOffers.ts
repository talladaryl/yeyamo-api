import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import { partnerOffersApi } from './partner-offers.api';
import type {
  CreateOfferInput,
  OfferScope,
  PartnerOfferDetail,
  PartnerOfferSummary,
  UpdateOfferInput,
} from './partner-offers.types';

/**
 * Clés du cache des offres réservables.
 *
 * <p>Les mises à jour sont **ciblées** : une publication ne touche que les deux listes
 * concernées et le détail de l'offre. Rien n'invalide le Feed ni les événements.</p>
 */
export const partnerOfferKeys = {
  list: (scope: OfferScope) => ['partner-offers', scope] as const,
  detail: (offerId: string) => ['partner-offer', offerId] as const,
};

export function usePartnerOffers(scope: OfferScope) {
  const profile = usePartnerProfile();
  return useQuery<PartnerOfferSummary[]>({
    queryKey: partnerOfferKeys.list(scope),
    queryFn: () => partnerOffersApi.list(scope),
    enabled: profile.data?.status === 'APPROVED' || profile.data?.status === 'SUSPENDED',
    staleTime: 30_000,
  });
}

export function usePartnerOffer(offerId: string) {
  return useQuery<PartnerOfferDetail>({
    queryKey: partnerOfferKeys.detail(offerId),
    queryFn: () => partnerOffersApi.detail(offerId),
    enabled: Boolean(offerId),
  });
}

export function useCreateOffer() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: CreateOfferInput) => partnerOffersApi.create(input),
    onSuccess: (offer) => {
      // Une offre nait en brouillon : seule cette portee change.
      client.setQueryData(partnerOfferKeys.detail(offer.id), offer);
      void client.invalidateQueries({ queryKey: partnerOfferKeys.list('draft') });
    },
  });
}

export function useUpdateOffer(offerId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: UpdateOfferInput) => partnerOffersApi.update(offerId, input),
    onSuccess: (offer) => {
      client.setQueryData(partnerOfferKeys.detail(offerId), offer);
      void client.invalidateQueries({ queryKey: partnerOfferKeys.list(scopeOf(offer)) });
    },
  });
}

export function usePublishOffer(offerId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () => partnerOffersApi.publish(offerId),
    onSuccess: (offer) => refreshAfterStatusChange(client, offerId, offer),
  });
}

export function useUnpublishOffer(offerId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () => partnerOffersApi.unpublish(offerId),
    onSuccess: (offer) => refreshAfterStatusChange(client, offerId, offer),
  });
}

/** Publier ou dépublier fait changer d'onglet : deux listes, pas trois. */
function refreshAfterStatusChange(
  client: ReturnType<typeof useQueryClient>,
  offerId: string,
  offer: PartnerOfferDetail,
) {
  client.setQueryData(partnerOfferKeys.detail(offerId), offer);
  void client.invalidateQueries({ queryKey: partnerOfferKeys.list('draft') });
  void client.invalidateQueries({ queryKey: partnerOfferKeys.list('active') });
}

/** L'onglet où l'offre se trouve après l'opération. */
function scopeOf(offer: PartnerOfferDetail): OfferScope {
  if (offer.status === 'DRAFT') return 'draft';
  if (offer.status === 'ARCHIVED' || offer.nextSlotStartsAt === null) return 'past';
  return 'active';
}
