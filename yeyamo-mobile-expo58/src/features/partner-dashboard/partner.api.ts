import { apiGet, apiPost, apiPut } from '@/services/api/client';

export const PARTNER_STATUSES = [
  'DRAFT', 'SUBMITTED', 'UNDER_REVIEW', 'NEEDS_INFO',
  'REQUIRES_CHANGES', 'APPROVED', 'REJECTED', 'SUSPENDED', 'DELETED',
] as const;

export type PartnerStatus = (typeof PARTNER_STATUSES)[number];


export interface PartnerProfile {
  id: string;
  legalName: string;
  tradeName: string | null;
  businessType: string;
  contactEmail: string;
  contactPhone: string | null;
  websiteUrl: string | null;
  description: string | null;
  primaryCountryCode: string | null;
  status: PartnerStatus;
  reviewComment: string | null;
  statusReason: string | null;
  statusChangedAt: string | null;
  submittedAt: string | null;
  verifiedAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface PartnerAnalyticsPoint {
  partnerId: string;
  statDate: string;
  totalViews: number;
  totalBookings: number;
  totalReviews: number;
  avgRating: number;
  grossBookingValue: number;
  totalCheckIns: number;
}

/**
 * Le tableau de bord du partenaire CONNECTE (G4 R76).
 *
 * <p>Aucun identifiant de partenaire : la route le lit dans le jeton. Il n'y a
 * donc rien a falsifier cote client, et rien a passer.</p>
 *
 * <p>`amountDueOnSite` est un montant DU, jamais encaisse : `PAYMENTS_ENABLED`
 * reste faux.</p>
 */
export interface PartnerDashboardSummary {
  partnerId: string;
  from: string;
  to: string;
  periodDays: number;
  timezone: string;
  postViews: number;
  confirmedBookings: number;
  bookedGuests: number;
  amountDueOnSite: number;
  currency: string;
  ticketsIssued: number;
  scannedEntries: number;
}

export interface ArtisanAnalytics {
  artisanId: string;
  period: { days: number; from: string; to: string };
  dataAvailable: boolean;
  totalSales: number | null;
  revenue: number | null;
  totalViews: number | null;
  newFollowers: number | null;
  dailyKpis: Array<{
    date: string;
    sales: number | null;
    revenue: number | null;
    totalViews: number | null;
    newFollowers: number | null;
    engagementRate: number | null;
    reachCountries: number | null;
  }>;
}

export interface CreatePartnerInput {
  legalName: string;
  tradeName: string | null;
  businessType: string;
  contactEmail: string;
  contactPhone: string | null;
  websiteUrl: string | null;
  description: string | null;
  primaryCountryCode: string | null;
}

export const partnerApi = {
  /**
   * Le dossier du compte courant.
   *
   * <p>T2-A 4.1. Un delai COURT et explicite. Le client general attend 15
   * secondes, et react-query rejoue deux fois : la garde de creation pouvait
   * donc rester sur « Verification de votre compte… » pres de cinquante
   * secondes, ce qui se lit comme un chargement infini. Cette lecture decide
   * d'un ECRAN, pas d'une ecriture : au-dela de trois secondes, mieux vaut
   * conclure et offrir « Actualiser » que faire attendre.</p>
   */
  me: () => apiGet<PartnerProfile>('/partners/me', { timeout: 3_000 }),
  create: (input: CreatePartnerInput) => apiPost<PartnerProfile>('/partners', input),
  update: (input: CreatePartnerInput) => apiPut<PartnerProfile>('/partners/me', input),
  submit: () => apiPost<PartnerProfile>('/partners/me/submit'),
  analytics: (partnerId: string) =>
    apiGet<PartnerAnalyticsPoint[]>(`/analytics/partners/${partnerId}/dashboard`),
  dashboard: (periodDays = 30) =>
    apiGet<PartnerDashboardSummary>(`/analytics/partners/me/dashboard?periodDays=${periodDays}`),
  artisanAnalytics: (periodDays: 7 | 30 | 90) =>
    apiGet<ArtisanAnalytics>(`/analytics/artisans/me?periodDays=${periodDays}`),
};
