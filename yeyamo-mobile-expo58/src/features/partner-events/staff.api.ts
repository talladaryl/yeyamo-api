import { apiDelete, apiGet, apiPost } from '@/services/api/client';
import type { StaffEvent, StaffMember } from './partner-events.types';

interface BackendStaff {
  id: string;
  eventId: string;
  displayName: string;
  role: StaffMember['role'];
  status: string;
}

/**
 * La réponse à une invitation (T2-D 5.1).
 *
 * <p>`assignmentId` et `displayName` sont TOUJOURS nuls : leur seule présence
 * disait que l'adresse a un compte YeYamo. La forme du record serveur n'a pas
 * changé — aucune version de l'application ne casse — mais plus rien n'y
 * distingue « compte existant » de « invitation en attente ».</p>
 */
interface BackendStaffByEmail {
  assignmentId: string | null;
  displayName: string | null;
  eventId: string;
  role: StaffMember['role'];
  /** `SENT` dans les deux cas. Ajout en fin de record côté serveur. */
  status?: string;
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
   * Invite un membre par son adresse, qu'il ait un compte YeYamo ou non.
   *
   * <p>T2-D 5.1 : `STAFF_ACCOUNT_NOT_FOUND` n'est plus rendu. Une adresse sans
   * compte donne une invitation en attente et un courriel, avec exactement la
   * même réponse qu'une adresse qui en a une — sans quoi l'organisateur
   * apprendrait qui a un compte.</p>
   *
   * <p>Erreurs restantes : `STAFF_LOOKUP_RATE_LIMITED` (trop de recherches),
   * `STAFF_ROLE_FORBIDDEN` (rôle réservé à l'administrateur).</p>
   */
  addByEmail: (partnerId: string, eventId: string, email: string): Promise<BackendStaffByEmail> =>
    apiPost<BackendStaffByEmail>(`/partners/${partnerId}/tickets/staff/by-email`, { email, eventId }),

  /**
   * Invite un membre par son « @identifiant » (H2 1.4).
   *
   * <p>L'équipe ne pouvait être invitée que par adresse e-mail : l'organisateur
   * devait donc demander son adresse à quelqu'un qu'il connaît déjà sur YeYamo.
   * Un @identifiant est public — il est affiché sur le profil — et le serveur le
   * résout lui-même.</p>
   *
   * <p>La réponse a la MÊME forme que celle de `addByEmail`, pour que l'écran
   * n'ait qu'un contrat à lire. Seule l'erreur diffère :
   * `STAFF_HANDLE_NOT_FOUND` quand personne ne porte cet identifiant — ce qui ne
   * révèle rien, contrairement à une adresse (T2-D 5.1).</p>
   */
  addByHandle: (partnerId: string, eventId: string, handle: string): Promise<BackendStaffByEmail> =>
    apiPost<BackendStaffByEmail>(`/partners/${partnerId}/tickets/staff/by-handle`, {
      handle: handle.trim().replace(/^@/, ''),
      eventId,
    }),

  remove: (partnerId: string, eventId: string, assignmentId: string) =>
    apiDelete<void>(`/partners/${partnerId}/tickets/events/${eventId}/staff/${assignmentId}`),

  /** Les événements dont je contrôle les billets : aucune donnée de vente ici. */
  myStaffEvents: () => apiGet<StaffEvent[]>('/tickets/staff/me/events'),
};
