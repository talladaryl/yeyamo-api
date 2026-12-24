import { apiGet, apiPost } from '@/services/api/client';
import { createIdempotencyKey } from '@/services/api/contracts';
import type { SpringPage } from '@/services/api/contracts';
import type {
  BookingQr,
  CancellationOutcome,
  MyBooking,
  OfferKind,
  PublicOffer,
} from './offers.types';

/**
 * Les routes de l'explorateur pour les offres réservables.
 *
 * <p>Lecture par `PublicOfferController` (`/api/v1/offers`) : seules les offres
 * publiées de partenaires approuvés en sortent, l'exclusion étant écrite dans la
 * requête du dépôt. La réservation, elle, passe par la route qui existait déjà
 * (`POST /api/v1/bookings`) : P5 n'en écrit pas une seconde, c'est le serveur qui
 * reconnaît l'offre derrière le créneau, calcule le montant et recopie les
 * conditions.</p>
 */
export const offersApi = {
  /**
   * Les offres publiées.
   *
   * <p>T2-B 3.1 : `placeId` est ajouté, facultatif, pour la fiche d'un lieu. Les
   * conditions de visibilité restent celles du serveur — publiée, partenaire
   * approuvé, au moins un créneau futur ouvert et non complet.</p>
   */
  list: (kind: OfferKind | null, page = 0, size = 20, placeId?: string) =>
    apiGet<SpringPage<PublicOffer>>('/offers', {
      params: { ...(kind ? { kind } : {}), ...(placeId ? { placeId } : {}), page, size },
    }),

  detail: (offerId: string) => apiGet<PublicOffer>(`/offers/${offerId}`),

  /**
   * Réserve un créneau.
   *
   * <p>Le montant n'est pas envoyé : il vient de l'offre. Pour une table, le serveur
   * ne prélève que l'acompte. La clé d'idempotence est **réutilisée** par une reprise
   * de la même tentative, pour ne jamais payer deux fois.</p>
   */
  book: (input: {
    slotId: string;
    partySize: number;
    operator?: string;
    phoneNumber?: string;
    idempotencyKey?: string;
  }) =>
    apiPost<MyBooking>(
      '/bookings',
      {
        slotId: input.slotId,
        quantity: input.partySize,
        ...(input.operator && input.phoneNumber
          ? { operator: input.operator, phoneNumber: input.phoneNumber }
          : {}),
      },
      {
        headers: { 'Idempotency-Key': input.idempotencyKey ?? createIdempotencyKey() },
        yeyamoTrace: { flow: 'offer-booking', stage: 'OFFER_BOOKING_CREATE' },
      },
    ),

  /**
   * Une réservation précise, pour suivre son paiement puis l'afficher.
   *
   * <p>La **liste** des réservations n'est pas déclarée ici : `GET /bookings/me` est
   * déjà lu par `profileApi.getUserReservations`, qui sert « Mes réservations ». Deux
   * chemins pour la même liste donneraient deux caches divergents.</p>
   */
  booking: (bookingId: string) => apiGet<MyBooking>(`/bookings/${bookingId}`),

  /** Le contenu du QR, pour une réservation confirmée dont on est le titulaire. */
  qr: (bookingId: string) => apiGet<BookingQr>(`/bookings/${bookingId}/qr`),

  /**
   * Annulation d'une réservation d'**offre**, selon la copie de ses conditions.
   *
   * <p>Route distincte de l'ancien `POST /bookings/{id}/cancel`, qui garde son contrat
   * pour les créneaux libres et les expériences. L'application choisit l'une ou l'autre
   * selon la présence d'`offerId` sur la réservation, et jamais selon une heuristique.
   * La réponse dit ce qui a réellement été décidé : `refundDue`, `refundAmount`,
   * `amountRetained`.</p>
   */
  cancel: (bookingId: string, reason: string) =>
    apiPost<CancellationOutcome>(`/bookings/${bookingId}/cancel-offer-booking`, { reason }, {
      yeyamoTrace: { flow: 'offer-booking', stage: 'OFFER_BOOKING_CANCEL' },
    }),
};
