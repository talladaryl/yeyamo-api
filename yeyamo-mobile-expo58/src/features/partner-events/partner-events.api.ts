import { apiGet, apiPost, apiPut } from '@/services/api/client';
import { createIdempotencyKey } from '@/services/api/contracts';
import type {
  PartnerEventDetail,
  PartnerEventInput,
  PartnerEventScope,
  PartnerEventSummary,
  PartnerEventUpdateInput,
} from './partner-events.types';

/**
 * Les routes d'un événement de partenaire, telles que `EventController` les expose.
 *
 * <p>Un événement de partenaire naît en **brouillon** et ne se publie que par sa
 * propre route, qui vérifie qu'il a au moins un type de billet et une image. Le
 * client ne décide donc jamais du statut : il n'envoie pas de champ `status`.</p>
 */
export const partnerEventsApi = {
  /** « Mes événements » : `GET /events/partner/me?scope=upcoming|draft|past`. */
  list: (scope: PartnerEventScope) =>
    apiGet<PartnerEventSummary[]>('/events/partner/me', { params: { scope } }),

  detail: (eventId: string) => apiGet<PartnerEventDetail>(`/events/${eventId}`),

  /**
   * Crée le brouillon. La clé d'idempotence évite un second événement si la réponse
   * se perd et que la personne appuie à nouveau.
   */
  create: (input: PartnerEventInput, idempotencyKey = createIdempotencyKey()) =>
    apiPost<PartnerEventDetail>('/events', input, {
      headers: { 'Idempotency-Key': idempotencyKey },
      yeyamoTrace: { flow: 'partner-event', stage: 'PARTNER_EVENT_CREATE' },
    }),

  update: (eventId: string, input: PartnerEventUpdateInput) =>
    apiPut<PartnerEventDetail>(`/events/${eventId}`, input, {
      yeyamoTrace: { flow: 'partner-event', stage: 'PARTNER_EVENT_UPDATE' },
    }),

  /** Exige un type de billet actif et une image : sinon `EVENT_PUBLISH_REQUIREMENTS_MISSING`. */
  publish: (eventId: string) => apiPost<PartnerEventDetail>(`/events/${eventId}/publish`, {}),

  /** Retour en brouillon, refusé dès la première vente (`EVENT_LOCKED_AFTER_SALES`). */
  unpublish: (eventId: string) => apiPost<PartnerEventDetail>(`/events/${eventId}/unpublish`, {}),
};
