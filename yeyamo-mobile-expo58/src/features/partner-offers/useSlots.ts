import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { offerSlotsApi } from './partner-offers.api';
import { partnerOfferKeys } from './usePartnerOffers';
import type { CreateSlotInput, OfferSlot, RecurrenceInput } from './partner-offers.types';

export const slotKeys = {
  list: (offerId: string, from?: string, until?: string) =>
    ['offer-slots', offerId, from ?? 'now', until ?? 'default'] as const,
  participants: (slotId: string) => ['slot-participants', slotId] as const,
};

export function useOfferSlots(offerId: string, from?: string, until?: string) {
  return useQuery<OfferSlot[]>({
    queryKey: slotKeys.list(offerId, from, until),
    queryFn: () => offerSlotsApi.list(offerId, from, until),
    enabled: Boolean(offerId),
    staleTime: 15_000,
  });
}

export function useCreateSlot(offerId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: CreateSlotInput) => offerSlotsApi.createOne(offerId, input),
    onSuccess: () => invalidateSlots(client, offerId),
  });
}

export function useCreateRecurrence(offerId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: RecurrenceInput) => offerSlotsApi.createRecurrence(offerId, input),
    onSuccess: () => invalidateSlots(client, offerId),
  });
}

/** Un même bouton ferme ou rouvre, selon l'état du créneau. */
export function useToggleSlot(offerId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ slotId, open }: { slotId: string; open: boolean }) =>
      (open ? offerSlotsApi.reopen(offerId, slotId) : offerSlotsApi.close(offerId, slotId)),
    onSuccess: (slot) => replaceSlot(client, offerId, slot),
  });
}

export function useChangeSlotCapacity(offerId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ slotId, capacity }: { slotId: string; capacity: number }) =>
      offerSlotsApi.changeCapacity(offerId, slotId, capacity),
    onSuccess: (slot) => replaceSlot(client, offerId, slot),
  });
}

export function useDeleteSlot(offerId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (slotId: string) => offerSlotsApi.remove(offerId, slotId),
    onSuccess: () => invalidateSlots(client, offerId),
  });
}

/**
 * La liste des créneaux de **cette** offre, et son détail — rien d'autre.
 *
 * <p>Les clés des créneaux portent la période ; l'invalidation est donc faite par
 * préfixe, pour que les semaines déjà chargées se rafraîchissent sans toucher au reste
 * du cache.</p>
 */
function invalidateSlots(client: ReturnType<typeof useQueryClient>, offerId: string) {
  void client.invalidateQueries({ queryKey: ['offer-slots', offerId] });
  void client.invalidateQueries({ queryKey: partnerOfferKeys.detail(offerId) });
}

/** Une écriture sur un créneau pose la réponse du serveur dans les listes en cache. */
function replaceSlot(client: ReturnType<typeof useQueryClient>, offerId: string, slot: OfferSlot) {
  client.setQueriesData<OfferSlot[]>({ queryKey: ['offer-slots', offerId] }, (slots) =>
    (slots ?? []).map((item) => (item.id === slot.id ? slot : item)));
}
