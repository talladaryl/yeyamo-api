import { useRef } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import { createIdempotencyKey } from '@/services/api/contracts';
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
  /**
   * La cle d'idempotence de la tentative en cours (C3 M2.6).
   *
   * <p><strong>Le defaut corrige.</strong> `partnerEventsApi.create` a une cle par
   * defaut, `createIdempotencyKey()`, evaluee a CHAQUE appel : une creation qui
   * expirait cote client -- 15 secondes, et Daryl l'a vu se couper deux fois --
   * repartait donc avec une cle NEUVE. Le serveur, qui deduplique sur
   * (proprietaire, cle), n'avait alors aucun moyen de reconnaitre la meme
   * demande : deux appuis, deux evenements. Le parcours explorateur
   * (`event-review.tsx`) tenait deja sa cle ; celui du partenaire, non.</p>
   *
   * <p>Une reference, et non un etat : la changer ne doit provoquer aucun rendu.
   * Elle n'est remise a zero qu'au succes, de sorte que tous les essais d'une
   * meme creation partagent une cle, et que la creation SUIVANTE en ait une
   * nouvelle.</p>
   */
  const attemptKey = useRef<string | null>(null);
  return useMutation({
    mutationFn: (input: PartnerEventInput) => {
      if (!attemptKey.current) attemptKey.current = createIdempotencyKey();
      return partnerEventsApi.create(input, attemptKey.current);
    },
    onSuccess: (event) => {
      attemptKey.current = null;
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
