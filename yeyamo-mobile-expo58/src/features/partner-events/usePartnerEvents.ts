import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import { partnerEventsApi } from './partner-events.api';
import type {
  PartnerEventDetail,
  PartnerEventInput,
  PartnerEventScope,
  PartnerEventSummary,
  PartnerEventUpdateInput,
} from './partner-events.types';

/**
 * Clés du cache des événements de partenaire.
 *
 * <p>Les mises à jour sont **ciblées** : une publication ne touche que la liste
 * concernée et le détail de l'événement. Rien n'invalide le Feed, qui se rechargerait
 * en entier sur une connexion mobile pour afficher un billet.</p>
 */
export const partnerEventKeys = {
  list: (scope: PartnerEventScope) => ['partner-events', scope] as const,
  detail: (eventId: string) => ['partner-event', eventId] as const,
};

/** Les trois portées, pour les rafraîchir ensemble quand un statut change. */
const SCOPES: PartnerEventScope[] = ['upcoming', 'draft', 'past'];

export function usePartnerEvents(scope: PartnerEventScope) {
  const profile = usePartnerProfile();
  return useQuery<PartnerEventSummary[]>({
    queryKey: partnerEventKeys.list(scope),
    queryFn: () => partnerEventsApi.list(scope),
    enabled: profile.data?.status === 'APPROVED' || profile.data?.status === 'SUSPENDED',
    staleTime: 30_000,
  });
}

export function usePartnerEvent(eventId: string) {
  return useQuery<PartnerEventDetail>({
    queryKey: partnerEventKeys.detail(eventId),
    queryFn: () => partnerEventsApi.detail(eventId),
    enabled: Boolean(eventId),
  });
}

export function useCreatePartnerEvent() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: PartnerEventInput) => partnerEventsApi.create(input),
    onSuccess: (event) => {
      // Un evenement nait en brouillon : seule cette portee change.
      client.setQueryData(partnerEventKeys.detail(event.id), event);
      void client.invalidateQueries({ queryKey: partnerEventKeys.list('draft') });
    },
  });
}

export function useUpdatePartnerEvent(eventId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: PartnerEventUpdateInput) => partnerEventsApi.update(eventId, input),
    onSuccess: (event) => {
      client.setQueryData(partnerEventKeys.detail(eventId), event);
      void client.invalidateQueries({ queryKey: partnerEventKeys.list(scopeOf(event)) });
    },
  });
}

export function usePublishPartnerEvent(eventId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () => partnerEventsApi.publish(eventId),
    onSuccess: (event) => refreshAfterStatusChange(client, eventId, event),
  });
}

export function useUnpublishPartnerEvent(eventId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () => partnerEventsApi.unpublish(eventId),
    onSuccess: (event) => refreshAfterStatusChange(client, eventId, event),
  });
}

/**
 * Publier ou dépublier fait **changer d'onglet** : les deux listes concernées sont
 * rechargées, pas les trois, et rien d'autre dans l'application.
 */
function refreshAfterStatusChange(
  client: ReturnType<typeof useQueryClient>,
  eventId: string,
  event: PartnerEventDetail,
) {
  client.setQueryData(partnerEventKeys.detail(eventId), event);
  const target = scopeOf(event);
  for (const scope of SCOPES) {
    if (scope === target || scope === 'draft' || scope === 'upcoming') {
      void client.invalidateQueries({ queryKey: partnerEventKeys.list(scope) });
    }
  }
}

/** L'onglet où un événement se trouve après l'opération. */
function scopeOf(event: PartnerEventDetail): PartnerEventScope {
  if (event.status === 'DRAFT' || event.status === 'PENDING' || event.status === 'PENDING_REVIEW') {
    return 'draft';
  }
  return new Date(event.endAt).getTime() < Date.now() ? 'past' : 'upcoming';
}
