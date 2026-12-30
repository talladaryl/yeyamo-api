/**
 * Les types des offres réservables, alignés sur les DTO du serveur.
 *
 * <p>Le DTO Java fait foi. Chaque écart par rapport au modèle annoncé est signalé ici
 * avec la classe qui l'impose :</p>
 * <ul>
 *   <li>`PartnerOfferSummary.upcomingBookings` et `unitPrice` existent bien
 *       (`OfferDtos.OfferSummaryView`), mais la vue porte aussi `currency` — gardée,
 *       parce que le serveur la rend et que l'affichage en dépend ;</li>
 *   <li>`PartnerOfferDetail` n'étend pas le résumé : `OfferDtos.OfferDetailView` porte
 *       ses propres champs, dont `countryCode` et `nextSlotStartsAt` ;</li>
 *   <li>le vocabulaire que les deux cotes partagent — `OfferKind`,
 *       `CancellationWindow`, `BookingStatus`, `OfferSlot`, les bornes et les
 *       libelles — est declare une seule fois dans `features/offers/offers.types.ts`
 *       et reexporte ici : c'est le contrat du **serveur**, pas celui d'un cote de
 *       l'application, et les ecrans partenaires gardent leurs imports ;</li>
 *   <li>`SlotParticipant.displayName` remplace l'identifiant de compte : le serveur
 *       résout le nom chez user-service et ne rend jamais l'identifiant
 *       (`OfferBookingService.ParticipantView`). La vue porte en plus `reference`,
 *       `amountRetained` et **`noShowAllowed`**, que l'écran lit au lieu de recalculer
 *       la tolérance de retard.</li>
 * </ul>
 */

import type {
  BookingStatus,
  CancellationWindow,
  OfferKind,
  OfferSlot,
} from '@/features/offers/offers.types';

export type {
  BookingStatus,
  CancellationWindow,
  OfferKind,
  OfferSlot,
} from '@/features/offers/offers.types';

/** `OfferStatus` (booking-service) : propre au partenaire, une offre publique l'est. */
export type OfferStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED';

export type OfferScope = 'active' | 'draft' | 'past';

/** `ProposedPlaceStatus` (booking-service). */
export type ProposedPlaceStatus = 'PENDING' | 'MATCHED' | 'VALIDATED' | 'REJECTED';

/** `OfferDtos.OfferSummaryView`. */
export interface PartnerOfferSummary {
  id: string;
  kind: OfferKind;
  title: string;
  status: OfferStatus;
  coverMediaId: string | null;
  locationName: string | null;
  unitPrice: number;
  currency: string;
  nextSlotStartsAt: string | null;
  upcomingBookings: number | null;
}

/** `OfferDtos.OfferDetailView`. */
export interface PartnerOfferDetail {
  id: string;
  kind: OfferKind;
  title: string;
  description: string | null;
  status: OfferStatus;
  coverMediaId: string | null;
  mediaIds: string[];
  placeId: string | null;
  locationName: string | null;
  locationAddress: string | null;
  locationLatitude: number | null;
  locationLongitude: number | null;
  proposedPlaceStatus: ProposedPlaceStatus | null;
  unitPrice: number;
  currency: string;
  /** `TABLE` seulement, et seulement si l'offre est payante. */
  depositRate: number | null;
  cancellationWindow: CancellationWindow;
  /** `TABLE` seulement. */
  lateToleranceMinutes: number | null;
  maxPartySize: number;
  hasConfirmedBookings: boolean;
  nextSlotStartsAt: string | null;
  upcomingBookings: number | null;
  countryCode: string | null;
}

/** `OfferDtos.ProposedPlace` : mêmes contraintes que pour un événement. */
export interface ProposedPlaceInput {
  name: string;
  address: string;
  city?: string;
  latitude: number;
  longitude: number;
  categoryId?: string;
}

/** `OfferDtos.CreateOffer`. `partnerId` n'y est pas : le serveur le pose. */
export interface CreateOfferInput {
  kind: OfferKind;
  title: string;
  description?: string;
  mediaIds: string[];
  placeId?: string;
  proposedPlace?: ProposedPlaceInput;
  unitPrice: number;
  depositRate?: number;
  cancellationWindow?: CancellationWindow;
  lateToleranceMinutes?: number;
  maxPartySize?: number;
  countryCode?: string;
}

/** `OfferDtos.UpdateOffer`. Les champs absents ne sont pas touchés. */
export interface UpdateOfferInput {
  title: string;
  description?: string;
  mediaIds?: string[];
  placeId?: string;
  proposedPlace?: ProposedPlaceInput;
  unitPrice?: number;
  depositRate?: number;
  cancellationWindow?: CancellationWindow;
  lateToleranceMinutes?: number;
  maxPartySize?: number;
}

/** `OfferDtos.CreateOfferSlot`. */
export interface CreateSlotInput {
  startsAt: string;
  endsAt: string;
  capacity: number;
}

export type Weekday = 'MON' | 'TUE' | 'WED' | 'THU' | 'FRI' | 'SAT' | 'SUN';

/** `OfferDtos.CreateRecurrence`. Les heures sont lues à l'heure de Douala. */
export interface RecurrenceInput {
  weekdays: Weekday[];
  /** « HH:mm », heure de Douala. */
  startTimes: string[];
  durationMinutes: number;
  /** « AAAA-MM-JJ ». */
  fromDate: string;
  untilDate: string;
  capacity: number;
}

/** `OfferDtos.RecurrenceResult`. */
export interface RecurrenceResult {
  created: number;
  skipped: number;
  slots: OfferSlot[];
}

/** `OfferBookingService.ParticipantView`. */
export interface SlotParticipant {
  bookingId: string;
  displayName: string;
  reference: string;
  partySize: number;
  status: BookingStatus;
  checkedInAt: string | null;
  amountPaid: number;
  amountRetained: number;
  /** Calculé par le serveur : « Absent » n'est proposé que s'il vaut vrai. */
  noShowAllowed: boolean;
}

/** `OfferBookingService.CheckInResult`. */
export interface CheckInResult {
  result: 'CHECKED_IN' | 'ALREADY_CHECKED_IN' | 'WRONG_SLOT' | 'NOT_CONFIRMED' | 'INVALID' | 'ACCESS_DENIED'
  /** F3.2 : la clé de tentative manquait. L'écran l'envoie toujours ; un refus ici est un défaut de l'application. */
  | 'IDEMPOTENCY_KEY_REQUIRED';
  bookingId: string | null;
  reference: string | null;
  partySize: number | null;
  status: BookingStatus | null;
  checkedInAt: string | null;
  /**
   * L'entrée partielle (F3.2). Absents d'une réponse d'avant F3.2.
   *
   * <p>`checkedInCount` est le cumul des entrées de la réservation, `remaining`
   * ce qui peut encore entrer, et `entered` combien viennent d'entrer PAR CE
   * SCAN — le seul qui permette au compteur de session d'être juste quand un
   * groupe entre d'un coup.</p>
   */
  checkedInCount?: number | null;
  remaining?: number | null;
  entered?: number | null;
}

export {
  BOOKING_QR_PREFIX,
  CANCELLATION_WINDOW_LABEL,
  CANCELLATION_WINDOW_MINUTES,
  defaultCancellationWindow,
  OFFER_LIMITS,
} from '@/features/offers/offers.types';
