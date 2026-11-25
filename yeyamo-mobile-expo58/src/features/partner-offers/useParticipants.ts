import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { participantsApi } from './participants.api';
import { slotKeys } from './useSlots';
import type { SlotParticipant } from './partner-offers.types';

export function useSlotParticipants(slotId: string) {
  return useQuery<SlotParticipant[]>({
    queryKey: slotKeys.participants(slotId),
    queryFn: () => participantsApi.list(slotId),
    enabled: Boolean(slotId),
    staleTime: 10_000,
  });
}

/**
 * Marque une présence ou une absence.
 *
 * <p>La réponse du serveur remplace la ligne concernée : rien d'autre n'est rechargé,
 * et le statut affiché est celui que le serveur a réellement posé. Le nom affiché est
 * conservé depuis la liste — la réponse d'une écriture ne résout pas les identités, et
 * l'écraser remplacerait « Awa Mbarga » par « Client XXXX ».</p>
 */
export function useMarkAttendance(slotId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ bookingId, status }: { bookingId: string; status: 'PRESENT' | 'NO_SHOW' }) =>
      participantsApi.markAttendance(bookingId, status),
    onSuccess: (updated) => {
      client.setQueryData<SlotParticipant[]>(slotKeys.participants(slotId), (participants) =>
        (participants ?? []).map((item) => (item.bookingId === updated.bookingId
          ? { ...updated, displayName: item.displayName }
          : item)));
    },
  });
}
