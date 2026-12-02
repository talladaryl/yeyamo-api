import { apiDelete, apiGet, apiPost } from '@/services/api/client';
import type { StaffEvent, StaffMember } from './partner-events.types';

interface BackendStaff {
  id: string;
  eventId: string;
  displayName: string;
  role: StaffMember['role'];
  status: string;
}

interface BackendStaffByEmail {
  assignmentId: string;
  displayName: string;
  eventId: string;
  role: StaffMember['role'];
}

/**
 * L'équipe d'un événement, et ce qu'un membre d'équipe voit de son côté.
 *
 * <p>L'adresse e-mail ne voyage que dans le **corps** de la requête, jamais dans une
 * URL ni dans un journal : c'est la raison d'être de `POST …/staff/by-email`. La
 * réponse ne porte que le nom affiché.</p>
 */
export const eventStaffApi = {
  list: async (partnerId: string, eventId: string): Promise<StaffMember[]> =>
    (await apiGet<BackendStaff[]>(`/partners/${partnerId}/tickets/events/${eventId}/staff`))
      .map((member) => ({
        assignmentId: member.id,
        displayName: member.displayName,
        eventId: member.eventId,
        role: member.role,
        status: member.status,
      })),

  /**
   * Ajoute un membre par l'adresse de son compte YeYamo.
   *
   * <p>Erreurs : `STAFF_ACCOUNT_NOT_FOUND` (aucun compte), `STAFF_LOOKUP_RATE_LIMITED`
   * (trop de recherches), `STAFF_ROLE_FORBIDDEN` (rôle réservé à l'administrateur).</p>
   */
  addByEmail: (partnerId: string, eventId: string, email: string): Promise<BackendStaffByEmail> =>
    apiPost<BackendStaffByEmail>(`/partners/${partnerId}/tickets/staff/by-email`, { email, eventId }),

  remove: (partnerId: string, eventId: string, assignmentId: string) =>
    apiDelete<void>(`/partners/${partnerId}/tickets/events/${eventId}/staff/${assignmentId}`),

  /** Les événements dont je contrôle les billets : aucune donnée de vente ici. */
  myStaffEvents: () => apiGet<StaffEvent[]>('/tickets/staff/me/events'),
};
