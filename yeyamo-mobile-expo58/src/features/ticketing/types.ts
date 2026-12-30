import type { CashInOperator } from '@/features/payments/cash-in';

export type TicketTypeStatus = 'ACTIVE' | 'SOLD_OUT' | 'DRAFT' | 'SALES_CLOSED';
export type TicketStatus = 'PENDING_PAYMENT' | 'VALID' | 'USED' | 'CANCELLED' | 'REFUNDED' | 'EXPIRED' | 'REVOKED';
export type TicketOrderStatus = 'CREATED' | 'AWAITING_PAYMENT' | 'PAID' | 'ISSUED' | 'CANCELLED' | 'EXPIRED' | 'REFUNDED' | 'PARTIALLY_REFUNDED';
export type ScanResult = 'VALID' | 'ALREADY_USED' | 'INVALID' | 'EXPIRED' | 'CANCELLED' | 'REFUNDED' | 'WRONG_EVENT' | 'WRONG_GATE' | 'NOT_YET_VALID' | 'ACCESS_DENIED';
export type StaffRole = 'EVENT_MANAGER' | 'ACCESS_CONTROLLER' | 'CASHIER' | 'SUPERVISOR';

export interface TicketType {
  id: string;
  eventId: string;
  name: string;
  price: number;
  stock: number;
  sold: number;
  status: TicketTypeStatus;
}

export interface TicketingDashboard {
  eventId: string;
  eventName: string;
  sold: number;
  revenue: number;
  checkedIn: number;
  entryRate: number;
  ticketTypes: TicketType[];
}

export interface CreateTicketTypeInput {
  name: string;
  description: string;
  price: number;
  quantity: number;
  salesStartDate: string;
  salesEndDate: string;
  maxPerBuyer: number;
  accessZone: string;
  entryInstructions: string;
}

export interface PublicTicketType {
  id: string;
  name: string;
  price: number;
  remaining: number;
  available: boolean;
  /**
   * La catégorie, posée par le serveur (T2-C 4.1).
   *
   * <p>Elle gouverne l'étiquette et l'ordre d'affichage. Absente d'une réponse
   * d'avant T2-C : le mapping retombe alors sur le code, comme la migration.</p>
   */
  category?: string | null;
}

/**
 * Pourquoi la billetterie n'a rien à vendre, quand elle n'a rien à vendre
 * (H2 1.2).
 *
 * <p>Une liste vide avait quatre causes, et l'écran les confondait toutes en
 * « Aucun billet disponible » — y compris pour un billet gratuit avec cinq
 * cents places libres dont la fenêtre de vente était fermée. Le serveur tranche
 * désormais, et l'écran se contente de le dire.</p>
 */
export type TicketSalesState =
  | 'ON_SALE'
  | 'SOLD_OUT'
  | 'SALES_CLOSED'
  | 'SALES_NOT_OPEN'
  | 'NO_TICKETS';

export interface PublicEventTickets {
  eventId: string;
  eventName?: string | null;
  currency: string;
  tickets: PublicTicketType[];
  /** Absent d'une réponse d'avant H2 1.2 : l'écran retombe alors sur le nombre de billets. */
  salesState?: TicketSalesState | null;
}

export type OwnedTicketStatus = 'UPCOMING' | 'USED' | 'PAST';

export interface OwnedTicket {
  id: string;
  eventTitle: string;
  eventImageUrl: string;
  eventDate: string;
  eventLocation: string;
  ticketType: string;
  accessZone: string;
  status: OwnedTicketStatus;
  maskedReference: string;
  qrCodeImageUrl: string | null;
}

export type ScanResultCode =
  | 'VALID' | 'ALREADY_USED' | 'INVALID' | 'WRONG_EVENT'
  | 'REFUNDED' | 'CANCELLED' | 'NETWORK_ERROR';

export interface TicketScanResult {
  code: ScanResultCode;
  checkedInCount?: number;
}

export interface TicketOrder {
  id: string; eventId: string; reference: string; total: number; currency: string; status: 'PENDING' | 'PAID' | 'CANCELLED';
}
export interface CreateTicketOrderInput {
  ticketTypeId: string;
  quantity: number;
  /**
   * Absents pour un billet gratuit : aucun paiement n'est demande, et
   * `CreateOrderRequest` (ticket-service) les accepte vides. Un total payant sans
   * eux est refuse par le serveur (`PAYMENT_OPERATOR_REQUIRED`).
   */
  operator?: CashInOperator | null;
  phoneNumber?: string | null;
}
export interface TicketAnalytics { sold: number; revenue: number; checkedIn: number; entryRate: number }

export interface CreateHoldRequest { eventId: string; ticketTypeId: string; quantity: number }
export interface HoldResponse { holdId: string; quantity: number; expiresAt: string; status: string }
export interface CreateOrderRequest {
  holdId: string;
  promotionCode: string | null;
  operator: CashInOperator | null;
  phoneNumber: string | null;
}
export interface TicketOrderResponse {
  orderId: string; reference: string; status: TicketOrderStatus; paymentStatus: string;
  totalAmount: number; currency: string; expiresAt: string;
}
export interface TicketSummary {
  ticketId: string; serialNumber: string; eventId: string; status: TicketStatus;
  issuedAt: string; usedAt: string | null;
  /** La catégorie, posée par le serveur (T2-C 4.4). Absente d'une réponse d'avant T2-C. */
  category?: string | null;
  /**
   * Ce que la CARTE affiche (F3.1) : le nom de l'événement, l'heure de la
   * séance et sa couverture.
   *
   * <p>Sans eux, la carte n'avait que `eventId` pour situer le billet, et elle
   * l'affichait tel quel. Nuls quand event-service ne répond pas : la carte
   * retombe alors sur un libellé neutre, jamais sur l'identifiant.</p>
   */
  eventTitle?: string | null;
  eventStartsAt?: string | null;
  eventCoverMediaId?: string | null;
}
export interface TicketQrResponse {
  ticketId: string; serialNumber: string; eventId: string; status: TicketStatus; qrToken: string;
}
export interface TicketDetailResponse {
  ticketId: string; orderId: string; eventId: string; ticketTypeId: string;
  serialNumber: string; status: TicketStatus; issuedAt: string | null;
  usedAt: string | null; cancelledAt: string | null; refundedAt: string | null;
  createdAt: string;
  /**
   * « Billet 2 sur 3 » (F3.2). Nuls quand la commande n'a qu'un billet.
   *
   * <p>Une commande de trois places émet déjà trois billets distincts, chacun
   * avec son QR ; rien ne le disait, et les trois écrans étaient identiques.</p>
   */
  seatIndex?: number | null;
  orderSize?: number | null;
  /** Le nom, l'heure et la couverture de l'événement (F3.1). */
  eventTitle?: string | null;
  eventStartsAt?: string | null;
  eventCoverMediaId?: string | null;
}
export interface ScanRequest {
  qrToken: string; eventId: string; gateId: string | null; deviceId: string | null;
  offlineReference: string | null; scannedAt: string | null;
}
export interface ScanResponse {
  result: ScanResult; reasonCode: string | null; ticketReferenceMasked: string | null;
  eventId: string; ticketTypeName: string | null; accessZone: string | null;
  ownerDisplayNameMasked: string | null; usedAt: string | null;
  firstScannerNameMasked: string | null; scanId: string;
  /**
   * La catégorie du billet validé (T2-C 4.4).
   *
   * <p>Nulle sur un refus : rien n'est validé, donc il n'y a aucune catégorie à
   * annoncer au portier.</p>
   */
  category?: string | null;
}
export interface ScanStatistics {
  eventId: string; validScans: number; alreadyUsedAttempts: number; invalidAttempts: number;
  accessDeniedAttempts: number; totalScans: number; successRate: number;
}

export interface TicketTypeResponse {
  id: string;
  saleConfigurationId: string;
  code: string;
  name: string;
  description: string | null;
  price: number;
  quantityTotal: number;
  quantityReserved: number;
  quantitySold: number;
  salesStartAt: string | null;
  salesEndAt: string | null;
  accessZone: string | null;
  gateInstructions: string | null;
  status: string;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface TicketAnalyticsMetric {
  date: string;
  dimensionType: string;
  dimensionValue: string;
  ticketsSold: number;
  scans: number;
  rejectedScans: number;
  revenue: number;
  commission: number;
  refunds: number;
  attendanceRate: number;
  suppressed: boolean;
}

export interface SpringTicketMetricsPage {
  content: TicketAnalyticsMetric[];
  totalPages: number;
  totalElements: number;
  last: boolean;
  size: number;
  number: number;
  numberOfElements: number;
  first: boolean;
  empty: boolean;
}
