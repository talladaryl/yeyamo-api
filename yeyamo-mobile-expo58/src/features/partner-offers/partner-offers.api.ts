import { apiDelete, apiGet, apiPatch, apiPost, apiPut } from '@/services/api/client';
import type {
  CreateOfferInput,
  CreateSlotInput,
  OfferScope,
  OfferSlot,
  PartnerOfferDetail,
  PartnerOfferSummary,
  RecurrenceInput,
  RecurrenceResult,
  UpdateOfferInput,
} from './partner-offers.types';

/**
 * Les routes du partenaire pour ses offres réservables (`OfferController`).
 *
 * <p>Préfixe `/booking-management/offers`, sous le garde-fou existant du service :
 * `/api/v1/booking-management/**` exige le rôle `ADMIN` ou `PARTNER`. Les anciennes
 * routes de créneaux (`/slots`, `/experience-slots`) ne sont pas touchées : elles
 * servent les créneaux libres et les expériences.</p>
 */
export const partnerOffersApi = {
  list: (scope: OfferScope) =>
    apiGet<PartnerOfferSummary[]>('/booking-management/offers/me', { params: { scope } }),

  detail: (offerId: string) => apiGet<PartnerOfferDetail>(`/booking-management/offers/${offerId}`),

  create: (input: CreateOfferInput) =>
    apiPost<PartnerOfferDetail>('/booking-management/offers', input, {
      yeyamoTrace: { flow: 'partner-offer', stage: 'PARTNER_OFFER_CREATE' },
    }),

  update: (offerId: string, input: UpdateOfferInput) =>
    apiPut<PartnerOfferDetail>(`/booking-management/offers/${offerId}`, input, {
      yeyamoTrace: { flow: 'partner-offer', stage: 'PARTNER_OFFER_UPDATE' },
    }),

  /** Exige une image et un créneau futur ouvert : sinon `OFFER_PUBLISH_REQUIREMENTS_MISSING`. */
  publish: (offerId: string) =>
    apiPost<PartnerOfferDetail>(`/booking-management/offers/${offerId}/publish`, {}),

  /** Refusé dès qu'une réservation active existe (`OFFER_LOCKED_AFTER_BOOKINGS`). */
  unpublish: (offerId: string) =>
    apiPost<PartnerOfferDetail>(`/booking-management/offers/${offerId}/unpublish`, {}),
};

/** Les créneaux d'une offre. */
export const offerSlotsApi = {
  list: (offerId: string, from?: string, until?: string) =>
    apiGet<OfferSlot[]>(`/booking-management/offers/${offerId}/slots`, { params: { from, until } }),

  createOne: (offerId: string, input: CreateSlotInput) =>
    apiPost<OfferSlot>(`/booking-management/offers/${offerId}/slots`, input),

  createRecurrence: (offerId: string, input: RecurrenceInput) =>
    apiPost<RecurrenceResult>(`/booking-management/offers/${offerId}/slots/recurrence`, input),

  close: (offerId: string, slotId: string) =>
    apiPost<OfferSlot>(`/booking-management/offers/${offerId}/slots/${slotId}/close`, {}),

  reopen: (offerId: string, slotId: string) =>
    apiPost<OfferSlot>(`/booking-management/offers/${offerId}/slots/${slotId}/reopen`, {}),

  changeCapacity: (offerId: string, slotId: string, capacity: number) =>
    apiPatch<OfferSlot>(`/booking-management/offers/${offerId}/slots/${slotId}/capacity`, { capacity }),

  /** Refusé s'il y a une réservation active : `SLOT_CANCEL_ADMIN_ONLY`. */
  remove: (offerId: string, slotId: string) =>
    apiDelete<void>(`/booking-management/offers/${offerId}/slots/${slotId}`),
};
