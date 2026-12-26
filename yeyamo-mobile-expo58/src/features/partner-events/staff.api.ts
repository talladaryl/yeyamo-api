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
/**
 * Refuse de construire une URL avec un identifiant manquant (3b.1 g).
 *
 * <p><strong>Le défaut qu'elle ferme.</strong> Les quatre appels de ce module
 * écrivaient `partnerId!` — une assertion TypeScript, effacée à l'exécution. Quand
 * le profil partenaire n'était pas encore chargé, l'URL devenait
 * `/partners/undefined/tickets/staff/by-handle` : une requête partait vers une
 * route qui n'existe pas, ou bien l'appel échouait avant, et l'écran affichait
 * « une erreur serveur est survenue » — en accusant le serveur d'un défaut qui
 * était chez nous.</p>
 *
 * <p>Elle lève une erreur NOMMÉE, que `errors.ts` sait traduire sans accuser
 * personne, et la trace dit lequel des identifiants manquait.</p>
 */
export class MissingIdentifierError extends Error {
  readonly code = 'CLIENT_IDENTIFIER_MISSING';

  /** `kind: 'client'` : `normalizeApiError` ne doit pas la prendre pour une panne serveur. */
  readonly kind = 'client' as const;

  constructor(readonly field: string) {
    /*
     * Le message est celui que la personne LIT, pas celui du développeur.
     *
     * <p>« Une erreur serveur est survenue » était faux et injuste : le serveur
     * n'avait rien reçu. La phrase dit ce qui se passe — l'espace partenaire
     * n'est pas encore prêt — et ce qu'il faut faire. Le champ manquant reste
     * dans `field`, pour la trace, et n'est jamais affiché.</p>
     */
    super('Votre espace partenaire n’est pas encore chargé. Réessayez dans un instant.');
    this.name = 'MissingIdentifierError';
  }
}

function required(value: string | null | undefined, field: string): string {
  const text = typeof value === 'string' ? value.trim() : '';
  if (!text || text === 'undefined' || text === 'null') {
    throw new MissingIdentifierError(field);
  }
  return text;
}

export const eventStaffApi = {
  list: async (partnerId: string, eventId: string): Promise<StaffMember[]> =>
    (await apiGet<BackendStaff[]>(
      `/partners/${required(partnerId, 'partnerId')}/tickets/events/${required(eventId, 'eventId')}/staff`))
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
    apiPost<BackendStaffByEmail>(`/partners/${required(partnerId, 'partnerId')}/tickets/staff/by-email`,
      { email, eventId: required(eventId, 'eventId') }),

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
    apiPost<BackendStaffByEmail>(`/partners/${required(partnerId, 'partnerId')}/tickets/staff/by-handle`, {
      handle: required(handle, 'handle').replace(/^@/, ''),
      eventId: required(eventId, 'eventId'),
    }),

  remove: (partnerId: string, eventId: string, assignmentId: string) =>
    apiDelete<void>(
      `/partners/${required(partnerId, 'partnerId')}/tickets/events/${required(eventId, 'eventId')}`
      + `/staff/${required(assignmentId, 'assignmentId')}`),

  /** Les événements dont je contrôle les billets : aucune donnée de vente ici. */
  myStaffEvents: () => apiGet<StaffEvent[]>('/tickets/staff/me/events'),
};
