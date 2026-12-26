import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import { eventStaffApi } from './staff.api';
import type { StaffEvent, StaffMember } from './partner-events.types';
import type { TeamInviteTarget } from './team-invite';

export const staffKeys = {
  event: (eventId: string) => ['event-staff', eventId] as const,
  mine: () => ['staff-events'] as const,
};

export function useEventStaff(eventId: string) {
  const partnerId = usePartnerProfile().data?.id;
  return useQuery<StaffMember[]>({
    queryKey: staffKeys.event(eventId),
    queryFn: () => eventStaffApi.list(partnerId!, eventId),
    enabled: Boolean(eventId && partnerId),
  });
}

export function useAddStaffByEmail(eventId: string) {
  const client = useQueryClient();
  const partnerId = usePartnerProfile().data?.id;
  return useMutation({
    mutationFn: (email: string) => eventStaffApi.addByEmail(partnerId!, eventId, email),
    onSuccess: () => {
      // La reponse ne porte pas le statut de l'affectation : la liste de cet
      // evenement, et elle seule, est relue.
      void client.invalidateQueries({ queryKey: staffKeys.event(eventId) });
    },
  });
}

/**
 * Invite par « @identifiant » ou par adresse, selon ce qui a été saisi (H2 1.4).
 *
 * <p>Une seule mutation pour les deux chemins : l'écran lit `readTeamInvite`, et
 * c'est cette lecture-là — et elle seule — qui choisit la route. Deux hooks
 * auraient laissé chaque écran refaire la distinction à sa façon.</p>
 */
export function useInviteToEventTeam(eventId: string) {
  const client = useQueryClient();
  const partnerId = usePartnerProfile().data?.id;
  return useMutation({
    mutationFn: (target: TeamInviteTarget) =>
      target.kind === 'HANDLE'
        ? eventStaffApi.addByHandle(partnerId!, eventId, target.value)
        : eventStaffApi.addByEmail(partnerId!, eventId, target.value),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: staffKeys.event(eventId) });
    },
  });
}

export function useRemoveStaff(eventId: string) {
  const client = useQueryClient();
  const partnerId = usePartnerProfile().data?.id;
  return useMutation({
    mutationFn: (assignmentId: string) => eventStaffApi.remove(partnerId!, eventId, assignmentId),
    onSuccess: (_result, assignmentId) => {
      client.setQueryData<StaffMember[]>(staffKeys.event(eventId), (members) =>
        (members ?? []).filter((member) => member.assignmentId !== assignmentId));
    },
  });
}

/**
 * Les événements que **je** contrôle, quel que soit mon type de compte.
 *
 * <p>Cette requête décide à elle seule de l'entrée « Contrôle des billets » dans le
 * menu du profil : une liste vide, et l'entrée n'apparaît pas. Elle n'est pas réservée
 * aux partenaires — un membre d'équipe est un compte ordinaire.</p>
 */
export function useMyStaffEvents(enabled = true) {
  return useQuery<StaffEvent[]>({
    queryKey: staffKeys.mine(),
    queryFn: () => eventStaffApi.myStaffEvents(),
    enabled,
    staleTime: 60_000,
    // Un compte qui n'est membre d'aucune equipe recoit une liste vide, pas une
    // erreur : inutile de reessayer.
    retry: false,
  });
}
