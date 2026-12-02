/**
 * Les types des offres réservables **côté explorateur**, et le vocabulaire que les deux
 * côtés partagent.
 *
 * <p>Le DTO Java fait foi. Les écarts par rapport au modèle annoncé sont signalés avec
 * la classe qui les impose :</p>
 * <ul>
 *   <li>`PublicOffer` suit `OfferDtos.PublicOfferView` : elle porte `partnerId` et
 *       `placePendingVerification` — qui n'existent pas dans la vue du partenaire — et
 *       **pas** de `status` : seules les offres publiées sortent par cette route ;</li>
 *   <li>`MyBooking` suit `BookingDtos.BookingView`. Les neuf derniers champs sont la
 *       **copie** des conditions posée sur la réservation : ils valent `null` pour une
 *       réservation d'avant P5, et c'est `offerId` qui dit quelle route d'annulation
 *       appeler ;</li>
 *   <li>`CancellationOutcome` suit `OfferBookingService.CancellationOutcome` : le texte
 *       de confirmation vient de cette réponse, jamais d'un calcul local.</li>
 * </ul>
 *
 * <p>Le vocabulaire déclaré ici — `OfferKind`, `CancellationWindow`, `BookingStatus`,
 * `OfferSlot`, les bornes et les libellés — est celui du **serveur**, pas d'un côté de
 * l'application : `partner-offers.types.ts` le réexporte pour que ses écrans gardent
 * leurs imports.</p>
 */

/** `OfferKind` (booking-service). */
export type OfferKind = 'ACTIVITY' | 'TABLE';

/** `CancellationWindow` (booking-service). */
export type CancellationWindow = 'MINUTES_30' | 'HOURS_2' | 'HOURS_24' | 'HOURS_48';

/** `BookingStatus` (booking-service), les trois dernières valeurs venant de P5. */
export type BookingStatus =
  | 'PENDING' | 'CONFIRMED' | 'CANCELLED' | 'COMPLETED'
  | 'CHECKED_IN' | 'NO_SHOW' | 'CANCELLED_LATE';

/** `PaymentStatus` (booking-service). */
export type BookingPaymentStatus =
  | 'NOT_REQUIRED' | 'AUTHORIZATION_PENDING' | 'AUTHORIZED' | 'FAILED'
  | 'REFUND_REQUESTED' | 'REFUNDED';

/** `OfferDtos.OfferSlotView`. */
export interface OfferSlot {
  id: string;
  offerId: string | null;
  startsAt: string;
  endsAt: string;
  capacity: number;
  reserved: number;
  available: number;
  status: 'OPEN' | 'CLOSED';
  open: boolean;
}

/** `OfferDtos.PublicOfferView` : le détail lu par un explorateur. */
export interface PublicOffer {
  id: string;
  kind: OfferKind;
  title: string;
  description: string | null;
  partnerId: string;
  coverMediaId: string | null;
  mediaIds: string[];
  placeId: string | null;
  locationName: string | null;
  locationAddress: string | null;
  locationLatitude: number | null;
  locationLongitude: number | null;
  /** Vrai quand le lieu est encore une proposition du partenaire. */
  placePendingVerification: boolean;
  /** Prix par personne pour une activité, prix moyen par couvert pour une table. */
  unitPrice: number;
  currency: string;
  /** `TABLE` payante seulement : la part du total payée d'avance. */
  depositRate: number | null;
  cancellationWindow: CancellationWindow;
  /** `TABLE` seulement. */
  lateToleranceMinutes: number | null;
  maxPartySize: number;
  /** Les créneaux ouverts des 30 prochains jours, dans l'ordre. */
  slots: OfferSlot[];
}

/** `BookingDtos.BookingView`. */
export interface MyBooking {
  id: string;
  reference: string;
  userId: string;
  activityId: string;
  slotId: string;
  quantity: number;
  unitPrice: number | null;
  totalAmount: number | null;
  currency: string | null;
  countryCode: string | null;
  status: BookingStatus;
  paymentStatus: BookingPaymentStatus;
  cancellationReason: string | null;
  createdAt: string;
  confirmedAt: string | null;
  cancelledAt: string | null;
  completedAt: string | null;
  activityType: 'ACTIVITY' | 'EXPERIENCE' | null;
  automaticRefundAvailable: boolean;
  /** Présent : la réservation suit les règles de P5. Absent : l'ancien chemin. */
  offerId: string | null;
  offerKind: OfferKind | null;
  depositRate: number | null;
  cancellationWindow: CancellationWindow | null;
  lateToleranceMinutes: number | null;
  slotStartsAt: string | null;
  /** Calculée par le serveur depuis la copie des conditions. */
  cancellationDeadline: string | null;
  amountRetained: number;
  checkedInAt: string | null;
}

/** `OfferBookingService.CancellationOutcome`. */
export interface CancellationOutcome {
  bookingId: string;
  status: BookingStatus;
  paymentStatus: BookingPaymentStatus;
  /** Vrai quand un remboursement manuel a été demandé. */
  refundDue: boolean;
  amountRetained: number;
  refundAmount: number;
}

/** `OfferBookingController.QrResponse`. */
export interface BookingQr {
  bookingId: string;
  token: string;
}

/** Les bornes que le serveur applique, reproduites pour la saisie. */
export const OFFER_LIMITS = {
  titleMin: 3,
  titleMax: 120,
  descriptionMax: 5000,
  mediaMax: 5,
  minimumPaidPrice: 100,
  depositRateMin: 10,
  depositRateMax: 50,
  depositRateDefault: 20,
  depositRateStep: 5,
  partySizeMax: 20,
  partySizeDefault: 10,
  /** Douze semaines, bornes comprises (`OfferSlotService.RECURRENCE_MAX_DAYS`). */
  recurrenceMaxDays: 84,
  /** `OfferSlotService.RECURRENCE_MAX_SLOTS`. */
  recurrenceMaxSlots: 200,
  lateTolerances: [15, 30] as const,
  tableSlotDurationDefault: 90,
} as const;

/**
 * Le préfixe d'un QR de réservation (`BookingQrTokenService.PREFIX`).
 *
 * <p>Distinct de celui des billets d'événement : le scanner sait sans deviner quelle
 * route appeler.</p>
 */
export const BOOKING_QR_PREFIX = 'YYB1.';

/** Le délai d'annulation par défaut, selon le type d'offre. */
export function defaultCancellationWindow(kind: OfferKind): CancellationWindow {
  return kind === 'TABLE' ? 'HOURS_2' : 'HOURS_48';
}

/** Comment chaque délai se dit à un client. */
export const CANCELLATION_WINDOW_LABEL: Record<CancellationWindow, string> = {
  MINUTES_30: '30 minutes',
  HOURS_2: '2 heures',
  HOURS_24: '24 heures',
  HOURS_48: '48 heures',
};

/** La durée du délai en minutes, pour la prévision d'annulation. */
export const CANCELLATION_WINDOW_MINUTES: Record<CancellationWindow, number> = {
  MINUTES_30: 30,
  HOURS_2: 120,
  HOURS_24: 1440,
  HOURS_48: 2880,
};
