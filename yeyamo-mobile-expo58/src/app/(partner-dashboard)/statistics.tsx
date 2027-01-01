import { useTypedT } from '@/features/language/useT';
import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Text, TouchableOpacity, View } from 'react-native';
import { PartnerPage } from '@/components/partner-dashboard/PartnerPage';
import { DashboardCard } from '@/components/partner-dashboard/DashboardCard';
import { useThemeStore } from '@/features/theme/theme.store';
import { useAuthStore } from '@/features/auth/auth.store';
import { usePartnerAnalyticsPoints, usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import {
  formatAmount,
  formatCount,
  formatRating,
  totalsFor,
  type DashboardPeriod,
} from '@/features/partner-dashboard/dashboard-metrics';
import { usePartnerEvents } from '@/features/partner-events/usePartnerEvents';
import { usePartnerOffers } from '@/features/partner-offers/usePartnerOffers';
import { useProfileStats } from '@/features/profile/useProfile';
import { placesApi } from '@/features/places/places.api';

/**
 * CP 7.1 — le tableau de bord du partenaire.
 *
 * <p>Constat de Daryl : « Statistiques » n'affichait que les vues.</p>
 *
 * <p>Il n'y avait pourtant rien à inventer : la série de
 * `GET /analytics/partners/{id}/dashboard` porte déjà vues, réservations, avis,
 * note moyenne, valeur brute et passages, jour par jour. Les autres indicateurs
 * viennent de routes qui existaient toutes — établissements, événements, offres,
 * abonnés, publications.</p>
 *
 * <p><strong>Une carte, une requête, un état.</strong> Les indicateurs viennent
 * de cinq services différents : une panne de l'un ne doit pas vider l'écran. Une
 * carte en erreur dit « Impossible de charger cette donnée » et propose
 * « Réessayer » ; les autres continuent d'afficher la leur.</p>
 *
 * <p>Ce que le serveur ne rend pas n'est pas affiché : aucune carte n'invente un
 * chiffre, et un indicateur sans mesure affiche un tiret, jamais un zéro.</p>
 */
export default function PartnerDashboardScreen() {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const [period, setPeriod] = useState<DashboardPeriod>(7);

  const profile = usePartnerProfile();
  const analytics = usePartnerAnalyticsPoints();
  const stats = useProfileStats();
  const events = usePartnerEvents('upcoming');
  const offers = usePartnerOffers('active');
  const establishments = useQuery({
    queryKey: ['partner', isDemo ? 'demo' : 'backend', 'establishments', 'count'],
    enabled: isDemo || Boolean(profile.data?.id),
    staleTime: 60_000,
    queryFn: () => placesApi.myPlaces(),
  });

  /** La même date de référence pour toutes les cartes : elles comptent la même période. */
  const reference = useMemo(() => new Date(), []);
  const totals = useMemo(
    () => totalsFor(analytics.data ?? [], period, reference),
    [analytics.data, period, reference],
  );

  const upcoming = events.data ?? [];
  const ticketsBooked = upcoming.reduce<number | null>((sum, event) => {
    if (typeof event.soldCount !== 'number') return sum;
    return (sum ?? 0) + event.soldCount;
  }, null);
  const placeCount = establishments.data
    ? establishments.data.page?.totalElements ?? establishments.data.content.length
    : null;
  const publishedPlaces = (establishments.data?.content ?? []).filter((place) => place.status === 'PUBLISHED').length;

  const periodHint = period === 7 ? translate('partner.last7Days') : translate('partner.last30Days');

  return (
    <PartnerPage title={translate('partner.dashboard')} subtitle={translate('partner.figuresReportedByTheServer')}>
      {/* La période s'applique aux cartes qui viennent de la série quotidienne. */}
      <View className="mb-4 mt-2 flex-row gap-2">
        {([7, 30] as const).map((value) => (
          <TouchableOpacity
            key={value}
            onPress={() => setPeriod(value)}
            className="px-4 py-2"
            style={{
              borderRadius: 12,
              backgroundColor: period === value ? colors.primary : colors.card,
              borderWidth: 1,
              borderColor: period === value ? colors.primary : colors.border,
            }}
            accessibilityRole="button"
            accessibilityState={{ selected: period === value }}
            accessibilityLabel={value === 7 ? translate('partner.last7Days') : translate('partner.last30Days')}
          >
            <Text className="text-xs font-bold" style={{ color: period === value ? '#FFFFFF' : colors.text }}>
              {value} {translate('partner.days')}
            </Text>
          </TouchableOpacity>
        ))}
      </View>

      <View className="mb-3 flex-row gap-3">
        <DashboardCard
          label={translate('partner.views')} icon="eye" hint={periodHint}
          value={formatCount(totals.views)}
          isLoading={analytics.isLoading} isError={analytics.isError}
          onRetry={() => void analytics.refetch()}
        />
        <DashboardCard
          label={translate('profile.reservations')} icon="calendar" hint={periodHint}
          value={formatCount(totals.bookings)}
          isLoading={analytics.isLoading} isError={analytics.isError}
          onRetry={() => void analytics.refetch()}
        />
      </View>

      <View className="mb-3 flex-row gap-3">
        <DashboardCard
          label={translate('partner.reviewsReceived')} icon="message-square" hint={periodHint}
          value={formatCount(totals.reviews)}
          isLoading={analytics.isLoading} isError={analytics.isError}
          onRetry={() => void analytics.refetch()}
        />
        <DashboardCard
          label={translate('partner.averageRating')} icon="star"
          hint={totals.reviews ? periodHint : translate('partner.noReviewsDuringThisPeriod')}
          value={formatRating(totals.averageRating)}
          isLoading={analytics.isLoading} isError={analytics.isError}
          onRetry={() => void analytics.refetch()}
        />
      </View>

      <View className="mb-3 flex-row gap-3">
        <DashboardCard
          label={translate('partner.bookingValue')} icon="credit-card" hint={periodHint}
          value={formatAmount(totals.grossBookingValue)}
          isLoading={analytics.isLoading} isError={analytics.isError}
          onRetry={() => void analytics.refetch()}
        />
        <DashboardCard
          label={translate('partner.ticketsChecked')} icon="check-circle" hint={periodHint}
          value={formatCount(totals.checkIns)}
          isLoading={analytics.isLoading} isError={analytics.isError}
          onRetry={() => void analytics.refetch()}
        />
      </View>

      <Text className="mb-2 mt-3 px-1 text-xs font-bold uppercase" style={{ color: colors.textMuted }}>
        {translate('partner.yourSpace')}
      </Text>

      <View className="mb-3 flex-row gap-3">
        <DashboardCard
          label={translate('partner.venues')} icon="home"
          hint={placeCount === null ? null : translate('partner.publishedTotal', { count: publishedPlaces })}
          value={formatCount(placeCount)}
          isLoading={establishments.isLoading} isError={establishments.isError}
          onRetry={() => void establishments.refetch()}
        />
        <DashboardCard
          label={translate('profile.followers')} icon="users"
          value={formatCount(stats.data?.followers_count ?? null)}
          isLoading={stats.isLoading} isError={stats.isError}
          onRetry={() => void stats.refetch()}
        />
      </View>

      <View className="mb-3 flex-row gap-3">
        <DashboardCard
          label={translate('profile.publications')} icon="image"
          value={formatCount(stats.data?.publications_count ?? null)}
          isLoading={stats.isLoading} isError={stats.isError}
          onRetry={() => void stats.refetch()}
        />
        <DashboardCard
          label={translate('explore.home.upcomingEvents')} icon="calendar"
          hint={ticketsBooked === null ? translate('partner.ticketDataUnavailable') : translate('partner.v0TicketSBooked', { v0: String(formatCount(ticketsBooked)) })}
          value={formatCount(events.data ? upcoming.length : null)}
          isLoading={events.isLoading} isError={events.isError}
          onRetry={() => void events.refetch()}
        />
      </View>

      <View className="mb-4 flex-row gap-3">
        <DashboardCard
          label={translate('partner.activeOffers')} icon="tag"
          value={formatCount(offers.data ? offers.data.length : null)}
          isLoading={offers.isLoading} isError={offers.isError}
          onRetry={() => void offers.refetch()}
        />
        <View className="flex-1" />
      </View>

      <View className="mb-4 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
        <Text className="text-xs leading-5" style={{ color: colors.textSecondary }}>
          {translate('partner.viewsIncludeBothYourProfileAndPosts')}
        </Text>
      </View>
    </PartnerPage>
  );
}
