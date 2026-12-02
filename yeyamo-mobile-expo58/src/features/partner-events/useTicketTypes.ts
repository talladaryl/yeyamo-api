import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import { DEFAULT_FEE_SCHEDULE } from '@/features/partner-shared/fees';
import { ticketTypesApi } from './ticket-types.api';
import { partnerEventKeys } from './usePartnerEvents';
import type { FeeSchedule, TicketTypeInput, TicketTypeView } from './partner-events.types';

export const ticketTypeKeys = {
  list: (eventId: string) => ['ticket-types', eventId] as const,
  fees: () => ['ticket-fees'] as const,
};

/** Le barème change rarement : une journée de fraîcheur suffit. */
const FEES_STALE_TIME = 24 * 60 * 60 * 1000;

export function useTicketTypes(eventId: string) {
  const profile = usePartnerProfile();
  const partnerId = profile.data?.id;
  return useQuery<TicketTypeView[]>({
    queryKey: ticketTypeKeys.list(eventId),
    queryFn: () => ticketTypesApi.list(partnerId!, eventId),
    enabled: Boolean(eventId && partnerId),
    staleTime: 15_000,
  });
}

/**
 * Le barème des frais.
 *
 * <p>`DEFAULT_FEE_SCHEDULE` sert de valeur initiale : l'écran annonce tout de suite
 * « Vous recevez environ … » plutôt qu'un vide, et la réponse du serveur remplace
 * cette valeur dès qu'elle arrive. Les deux disent la même chose aujourd'hui ; c'est
 * le serveur qui tranche.</p>
 */
export function useTicketFees() {
  return useQuery<FeeSchedule>({
    queryKey: ticketTypeKeys.fees(),
    queryFn: () => ticketTypesApi.fees(),
    staleTime: FEES_STALE_TIME,
    gcTime: FEES_STALE_TIME,
    placeholderData: DEFAULT_FEE_SCHEDULE,
  });
}

export function useCreateTicketType(eventId: string) {
  const client = useQueryClient();
  const partnerId = usePartnerProfile().data?.id;
  return useMutation({
    mutationFn: (input: TicketTypeInput) => ticketTypesApi.create(partnerId!, eventId, input),
    onSuccess: (created) => appendType(client, eventId, created),
  });
}

export function useUpdateTicketType(eventId: string) {
  const client = useQueryClient();
  const partnerId = usePartnerProfile().data?.id;
  return useMutation({
    mutationFn: ({ typeId, input }: { typeId: string; input: TicketTypeInput }) =>
      ticketTypesApi.update(partnerId!, typeId, input),
    onSuccess: (updated) => replaceType(client, eventId, updated),
  });
}

export function useSetTicketTypeActive(eventId: string) {
  const client = useQueryClient();
  const partnerId = usePartnerProfile().data?.id;
  return useMutation({
    mutationFn: ({ typeId, active }: { typeId: string; active: boolean }) =>
      ticketTypesApi.setActive(partnerId!, typeId, active),
    onSuccess: (updated) => replaceType(client, eventId, updated),
  });
}

export function useDeleteTicketType(eventId: string) {
  const client = useQueryClient();
  const partnerId = usePartnerProfile().data?.id;
  return useMutation({
    mutationFn: (typeId: string) => ticketTypesApi.remove(partnerId!, typeId),
    onSuccess: (_result, typeId) => {
      client.setQueryData<TicketTypeView[]>(ticketTypeKeys.list(eventId), (types) =>
        (types ?? []).filter((type) => type.id !== typeId));
      void client.invalidateQueries({ queryKey: partnerEventKeys.detail(eventId) });
    },
  });
}

/**
 * Les trois écritures posent la réponse du serveur dans la liste déjà en cache, puis
 * ne rafraîchissent que le détail de **cet** événement — jamais la billetterie des
 * autres, ni le Feed.
 */
function appendType(client: ReturnType<typeof useQueryClient>, eventId: string, created: TicketTypeView) {
  client.setQueryData<TicketTypeView[]>(ticketTypeKeys.list(eventId), (types) => [...(types ?? []), created]);
  void client.invalidateQueries({ queryKey: partnerEventKeys.detail(eventId) });
}

function replaceType(client: ReturnType<typeof useQueryClient>, eventId: string, updated: TicketTypeView) {
  client.setQueryData<TicketTypeView[]>(ticketTypeKeys.list(eventId), (types) =>
    (types ?? []).map((type) => (type.id === updated.id ? updated : type)));
}
