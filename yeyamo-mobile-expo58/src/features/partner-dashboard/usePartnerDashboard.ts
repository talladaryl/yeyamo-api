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
export function usePartnerProfile(enabled = true) {
  const isDemo = useDemoPartner();
  return useQuery({
    enabled,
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
