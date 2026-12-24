import type { TicketCategory } from '@/features/ticketing/ticket-category';
/**
 * Les types des événements de partenaire, alignés sur les DTO du serveur.
 *
 * <p>Le DTO Java fait foi. Là où ce fichier s'écarte du modèle annoncé par le cahier
 * des charges, la classe serveur est citée et l'écart expliqué :</p>
 * <ul>
 *   <li>**aucun `categoryId` sur l'événement** : `EventRequest` et
 *       `EventUpdateRequest` n'en ont pas. La seule catégorie que le serveur accepte
 *       est celle d'un lieu proposé ({@link ProposedPlaceInput}, champ `categoryId`
 *       de `ProposedPlaceRequest`) ;</li>
 *   <li>**pas de `locationAddress` dans le résumé** : `PartnerEventSummaryResponse`
 *       ne porte que `locationName` ;</li>
 *   <li>**ni `presentedStatus` ni `soldCount` dans le détail** : `EventResponse` ne
 *       les a pas. L'écran de détail lit l'état terminé dans la liste
 *       (`presentedStatus`) et les ventes dans les types de billets
 *       (`quantitySold`), qui sont la source de vérité du vendu.</li>
 * </ul>
 */

/** `EventStatus` (event-service). */
export type PartnerEventStatus =
  | 'DRAFT' | 'PENDING' | 'PENDING_REVIEW' | 'PUBLISHED' | 'SUSPENDED'
  | 'REJECTED' | 'ARCHIVED' | 'CANCELLED' | 'COMPLETED';

/** Portées de `GET /api/v1/events/partner/me`. */
export type PartnerEventScope = 'upcoming' | 'draft' | 'past';

/** `OrganizerType` (event-service). */
export type EventOrganizerType = 'EXPLORER' | 'PARTNER';

/** `ProposedPlaceStatus` (event-service). */
export type ProposedPlaceStatus = 'PENDING' | 'MATCHED' | 'VALIDATED' | 'REJECTED';

/** Une ligne de « Mes événements » : `PartnerEventSummaryResponse`. */
export interface PartnerEventSummary {
  id: string;
  title: string;
  status: PartnerEventStatus;
  /** `COMPLETED` pour un événement publié dont la fin est passée : déduit à la lecture. */
  presentedStatus: PartnerEventStatus;
  startAt: string;
  endAt: string;
  placeId: string | null;
  locationName: string | null;
  coverMediaId: string | null;
  capacity: number | null;
  /** `null` quand la billetterie n'a pas répondu : une lecture n'échoue pas pour cela. */
  soldCount: number | null;
}

/** Le détail d'un événement : `EventResponse`. */
export interface PartnerEventDetail {
  id: string;
  title: string;
  description: string | null;
  status: PartnerEventStatus;
  startAt: string;
  endAt: string;
  capacity: number | null;
  registeredCount: number;
  placeId: string | null;
  locationName: string | null;
  locationAddress: string | null;
  locationLatitude: number | null;
  locationLongitude: number | null;
  coverMediaId: string | null;
  /** Position 0 = couverture. */
  mediaIds: string[];
  organizerType: EventOrganizerType;
  partnerId: string | null;
  countryCode: string | null;
  proposedPlaceStatus: ProposedPlaceStatus | null;
  ownerUserId: string | null;
}

/**
 * Un lieu que le partenaire signale : `ProposedPlaceRequest`.
 *
 * <p>Contraintes du serveur, reproduites à l'identique côté mobile :
 * `name` non vide, 255 caractères au plus ; `address` non vide, 500 au plus ;
 * `city` 160 au plus ; `latitude` et `longitude` **obligatoires**, de -90 à 90 et de
 * -180 à 180.</p>
 */
export interface ProposedPlaceInput {
  name: string;
  address: string;
  city?: string;
  latitude: number;
  longitude: number;
  /** Catégorie de lieu (`PlaceCategory#id`), transportée en texte par le DTO. */
  categoryId?: string;
}

/** Les bornes que le serveur applique, pour les appliquer aussi à la saisie. */
export const PROPOSED_PLACE_LIMITS = {
  nameMax: 255,
  addressMax: 500,
  cityMax: 160,
} as const;

/** `EventService.validatePartnerEvent` : titre de 3 à 120, description de 5 000 au plus. */
export const PARTNER_EVENT_LIMITS = {
  titleMin: 3,
  titleMax: 120,
  descriptionMax: 5000,
  mediaMax: 5,
} as const;

/**
 * Ce que la création envoie : `EventRequest`, réduit à ce qu'un partenaire remplit.
 *
 * <p>`placeId` **ou** `proposedPlace`, jamais les deux : le serveur refuse la paire
 * par `EVENT_PLACE_CONFLICT` et l'absence des deux par `EVENT_PLACE_REQUIRED`. Pour
 * un lieu existant, le mobile n'envoie **que** `placeId` : le serveur recopie nom,
 * adresse et coordonnées depuis place-service.</p>
 */
export interface PartnerEventInput {
  organizerType: 'PARTNER';
  title: string;
  description?: string;
  startAt: string;
  endAt: string;
  capacity?: number | null;
  countryCode?: string;
  mediaIds: string[];
  placeId?: string;
  proposedPlace?: ProposedPlaceInput;
}

/** Ce que la modification envoie : `EventUpdateRequest`. */
export interface PartnerEventUpdateInput {
  title: string;
  description?: string;
  startAt: string;
  endAt: string;
  capacity?: number | null;
  /** Absente, la galerie n'est pas touchée. */
  mediaIds?: string[];
  placeId?: string;
  proposedPlace?: ProposedPlaceInput;
}

/**
 * Un type de billet : `TicketTypeEntity` (ticket-service).
 *
 * <p>`active` est dérivé de `status` (`ACTIVE` ou `INACTIVE`) : l'entité n'a pas de
 * booléen, et `PATCH …/active` écrit l'un ou l'autre.</p>
 */
export interface TicketTypeView {
  id: string;
  code: string;
  name: string;
  description: string | null;
  /** 0 = gratuit. */
  price: number;
  quantityTotal: number;
  quantitySold: number;
  salesStartAt: string | null;
  salesEndAt: string | null;
  active: boolean;
  /** La catégorie, posée par le serveur (T2-C 4.1). `STANDARD` à défaut. */
  category: TicketCategory;
}

/** `PartnerTicketController.TypeRequest`. */
export interface TicketTypeInput {
  /** Généré depuis le nom, unique dans l'événement. */
  code: string;
  name: string;
  description?: string;
  price: number;
  quantity: number;
  salesStartAt?: string;
  salesEndAt?: string;
  /**
   * La catégorie choisie (T2-C 4.2).
   *
   * <p>Une catégorie au plus une fois par événement : le serveur refuse en 409
   * `TICKET_CATEGORY_ALREADY_USED`, et un index UNIQUE le garantit en base.</p>
   */
  category: TicketCategory;
}

/** `FeeScheduleController.FeeResponse`. */
export interface FeeSchedule {
  platformRate: number;
  providerRate: number;
  totalDeductedRate: number;
  minimumPaidPrice: number;
  buyerSurchargeRate: number;
  currency: string;
  /**
   * CP 4.1. Vrai quand un type de billet PAYANT peut être créé.
   *
   * <p>Faux en V1 : le serveur refuse alors la création d'un type payant avec
   * `409 PAID_TICKETS_UNAVAILABLE`. L'écran le lit pour l'annoncer AVANT la
   * saisie, plutôt que de laisser le partenaire fixer un prix pour rien. Absent
   * vaut faux : un serveur antérieur à CP 4.1 ne vend pas non plus.</p>
   */
  paidTicketsEnabled: boolean;
}

/**
 * Un membre d'équipe : `PartnerTicketController.StaffResponse`, réduit à ce que
 * l'écran montre. Le serveur ne rend jamais l'adresse e-mail du compte.
 */
export interface StaffMember {
  assignmentId: string;
  displayName: string;
  eventId: string;
  role: 'EVENT_MANAGER' | 'ACCESS_CONTROLLER' | 'CASHIER' | 'SUPERVISOR';
  status: string;
}

/** Un événement à contrôler : `StaffEventsController.StaffEvent`. */
export interface StaffEvent {
  eventId: string;
  title: string;
  startAt: string | null;
  endAt: string | null;
  placeId: string | null;
  locationName: string | null;
  role: string;
}
