import { useQuery } from '@tanstack/react-query';
import { useAuthStore } from '@/features/auth/auth.store';
import { dashboardMetrics, statisticCards } from './mockData';
import { partnerApi } from './partner.api';
import type { DashboardMetrics, StatisticCard } from './types';
import { placesApi } from '@/features/places/places.api';

function useDemoPartner() {
  return useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
}

/**
 * Le dossier partenaire du compte courant.
 *
 * <p>`enabled` est vrai par defaut : tous les appelants d'avant C2 gardent leur
 * comportement. Le parametre existe pour le menu du profil, ouvert par TOUT le
 * monde : sans lui, chaque explorateur declencherait un `GET /partners/me` qui
 * ne peut rendre que 404.</p>
 */
/**
 * Les reponses sur lesquelles rejouer n'apprend rien (T2-A 4.1).
 *
 * <p>404 : ce compte n'a pas de dossier -- une reponse DEFINITIVE, pas une
 * panne. 403 : le role manque dans le jeton, et rejouer la meme requete avec le
 * meme jeton rendra le meme refus. Les rejouer faisait attendre la garde de
 * creation pendant des dizaines de secondes pour un resultat connu d'avance.</p>
 */
function isTerminalPartnerAnswer(error: unknown): boolean {
  const status = (error as { status?: number } | null)?.status;
  return status === 403 || status === 404;
}

export function usePartnerProfile(enabled = true) {
  const isDemo = useDemoPartner();
  return useQuery({
    enabled,
    // T2-A 4.1. Au plus une reprise, et aucune sur une reponse terminale : la
    // garde de creation doit conclure en moins de trois secondes.
    retry: (failureCount, error) => !isTerminalPartnerAnswer(error) && failureCount < 1,
    // Un remontage ne relance pas la lecture : c'est ce qui faisait repasser la
    // garde par son etat de chargement et remplacer le navigateur deja monte.
    staleTime: 60_000,
    queryKey: ['partner', isDemo ? 'demo' : 'backend', 'profile'],
    queryFn: () => isDemo
      ? Promise.resolve({
          id: 'demo-partner',
          legalName: 'La Falaise Resort',
          tradeName: 'La Falaise Resort',
          businessType: 'HOTEL',
          contactEmail: 'partner.demo@yeyamo.com',
          contactPhone: null,
          websiteUrl: null,
          description: null,
          primaryCountryCode: 'CM',
          status: 'APPROVED' as const,
          reviewComment: null,
          statusReason: null,
          statusChangedAt: new Date(0).toISOString(),
          submittedAt: new Date(0).toISOString(),
          verifiedAt: new Date(0).toISOString(),
          createdAt: new Date(0).toISOString(),
          updatedAt: new Date(0).toISOString(),
        })
      : partnerApi.me(),
  });
}

/**
 * La serie quotidienne brute de `GET /analytics/partners/{id}/dashboard` (CP 7.1).
 *
 * <p>Separee de {@link usePartnerStatistics}, qui en tire deux cartes agregees :
 * le tableau de bord, lui, a besoin des POINTS pour calculer sur 7 et sur 30
 * jours. Meme cle de cache qu'avant pour la partie commune -- une seule requete
 * sert les deux lectures.</p>
 */
export function usePartnerAnalyticsPoints() {
  const isDemo = useDemoPartner();
  const profile = usePartnerProfile();
  return useQuery({
    queryKey: ['partner', isDemo ? 'demo' : 'backend', 'analytics-points', profile.data?.id],
    enabled: isDemo || Boolean(profile.data?.id),
    staleTime: 60_000,
    queryFn: async () => {
      if (isDemo) {
        const today = Date.now();
        return Array.from({ length: 30 }, (unused, index) => ({
          partnerId: 'demo-partner',
          statDate: new Date(today - index * 86_400_000).toISOString().slice(0, 10),
          totalViews: 40 + ((index * 7) % 35),
          totalBookings: index % 4,
          totalReviews: index % 5 === 0 ? 1 : 0,
          avgRating: 4.5,
          grossBookingValue: (index % 4) * 12_500,
          totalCheckIns: index % 3,
        }));
      }
      return partnerApi.analytics(profile.data!.id);
    },
  });
}

/**
 * Les indicateurs du tableau de bord partenaire (G4 R76).
 *
 * <p>Une seule lecture, bornee a la periode, et le partenaire vient du jeton :
 * ce crochet ne prend AUCUN identifiant, parce qu'il n'y a rien a lui passer.</p>
 *
 * <p>404 est une reponse DEFINITIVE -- ce compte n'a pas de dossier partenaire
 * -- et non une panne : on ne la rejoue pas.</p>
 */
export function usePartnerDashboard(periodDays = 30) {
  const isDemo = useDemoPartner();
  return useQuery({
    queryKey: ['partner', isDemo ? 'demo' : 'backend', 'dashboard', periodDays],
    staleTime: 60_000,
    retry: (failureCount, error) => !isTerminalPartnerAnswer(error) && failureCount < 1,
    queryFn: async () => {
      if (isDemo) {
        const today = new Date();
        return {
          partnerId: 'demo-partner',
          from: new Date(today.getTime() - 29 * 86_400_000).toISOString().slice(0, 10),
          to: today.toISOString().slice(0, 10),
          periodDays,
          timezone: 'Africa/Douala',
          postViews: 1_284,
          confirmedBookings: 12,
          bookedGuests: 31,
          amountDueOnSite: 148_500,
          currency: 'XAF',
          ticketsIssued: 46,
          scannedEntries: 38,
        };
      }
      return partnerApi.dashboard(periodDays);
    },
  });
}

export function usePartnerStatistics() {
  const isDemo = useDemoPartner();
  const profile = usePartnerProfile();
  return useQuery({
    queryKey: ['partner', isDemo ? 'demo' : 'backend', 'statistics', profile.data?.id],
    enabled: isDemo || Boolean(profile.data?.id),
    queryFn: async (): Promise<{
      cards: StatisticCard[];
      bars: number[];
      metrics: DashboardMetrics;
    }> => {
      if (isDemo) {
        return { cards: statisticCards, bars: [34, 48, 42, 68, 56, 78, 64, 84], metrics: dashboardMetrics };
      }
      const [points, places] = await Promise.all([
        partnerApi.analytics(profile.data!.id),
        placesApi.myPlaces().catch(() => null),
      ]);
      const views = points.map((point) => point.totalViews);
      const maxViews = Math.max(1, ...views);
      const totalViews = views.reduce((sum, value) => sum + value, 0);
      const bookings = points.reduce((sum, point) => sum + point.totalBookings, 0);
      return {
        cards: [
          { label: 'Total des vues', value: String(totalViews), change: '', isPositive: true },
          { label: 'Réservations', value: String(bookings), change: '', isPositive: true },
        ],
        bars: views.slice(-8).map((value) => Math.round((value / maxViews) * 100)),
        metrics: {
          publications: null,
          views: totalViews,
          establishments: places?.page?.totalElements ?? places?.content.length ?? null,
        },
      };
    },
  });
}
