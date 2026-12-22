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

  const periodHint = period === 7 ? '7 derniers jours' : '30 derniers jours';

  return (
    <PartnerPage title="Tableau de bord" subtitle="Vos chiffres, tels que le serveur les mesure">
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
            accessibilityLabel={value === 7 ? '7 derniers jours' : '30 derniers jours'}
          >
            <Text className="text-xs font-bold" style={{ color: period === value ? '#FFFFFF' : colors.text }}>
              {value} jours
            </Text>
          </TouchableOpacity>
        ))}
      </View>

      <View className="mb-3 flex-row gap-3">
        <DashboardCard
          label="Vues" icon="eye" hint={periodHint}
          value={formatCount(totals.views)}
          isLoading={analytics.isLoading} isError={analytics.isError}
          onRetry={() => void analytics.refetch()}
        />
        <DashboardCard
          label="Réservations" icon="calendar" hint={periodHint}
          value={formatCount(totals.bookings)}
          isLoading={analytics.isLoading} isError={analytics.isError}
          onRetry={() => void analytics.refetch()}
        />
      </View>

      <View className="mb-3 flex-row gap-3">
        <DashboardCard
          label="Avis reçus" icon="message-square" hint={periodHint}
          value={formatCount(totals.reviews)}
          isLoading={analytics.isLoading} isError={analytics.isError}
          onRetry={() => void analytics.refetch()}
        />
        <DashboardCard
          label="Note moyenne" icon="star"
          hint={totals.reviews ? periodHint : 'Aucun avis sur la période'}
          value={formatRating(totals.averageRating)}
          isLoading={analytics.isLoading} isError={analytics.isError}
          onRetry={() => void analytics.refetch()}
        />
      </View>

      <View className="mb-3 flex-row gap-3">
        <DashboardCard
          label="Valeur des réservations" icon="credit-card" hint={periodHint}
          value={formatAmount(totals.grossBookingValue)}
          isLoading={analytics.isLoading} isError={analytics.isError}
          onRetry={() => void analytics.refetch()}
        />
        <DashboardCard
          label="Entrées contrôlées" icon="check-circle" hint={periodHint}
          value={formatCount(totals.checkIns)}
          isLoading={analytics.isLoading} isError={analytics.isError}
          onRetry={() => void analytics.refetch()}
        />
      </View>

      <Text className="mb-2 mt-3 px-1 text-xs font-bold uppercase" style={{ color: colors.textMuted }}>
        Votre espace
      </Text>

      <View className="mb-3 flex-row gap-3">
        <DashboardCard
          label="Établissements" icon="home"
          hint={placeCount === null ? null : `${publishedPlaces} publié${publishedPlaces > 1 ? 's' : ''}`}
          value={formatCount(placeCount)}
          isLoading={establishments.isLoading} isError={establishments.isError}
          onRetry={() => void establishments.refetch()}
        />
        <DashboardCard
          label="Abonnés" icon="users"
          value={formatCount(stats.data?.followers_count ?? null)}
          isLoading={stats.isLoading} isError={stats.isError}
          onRetry={() => void stats.refetch()}
        />
      </View>

      <View className="mb-3 flex-row gap-3">
        <DashboardCard
          label="Publications" icon="image"
          value={formatCount(stats.data?.publications_count ?? null)}
          isLoading={stats.isLoading} isError={stats.isError}
          onRetry={() => void stats.refetch()}
        />
        <DashboardCard
          label="Événements à venir" icon="calendar"
          hint={ticketsBooked === null ? 'Billetterie non lue' : `${formatCount(ticketsBooked)} billet(s) réservé(s)`}
          value={formatCount(events.data ? upcoming.length : null)}
          isLoading={events.isLoading} isError={events.isError}
          onRetry={() => void events.refetch()}
        />
      </View>

      <View className="mb-4 flex-row gap-3">
        <DashboardCard
          label="Offres actives" icon="tag"
          value={formatCount(offers.data ? offers.data.length : null)}
          isLoading={offers.isLoading} isError={offers.isError}
          onRetry={() => void offers.refetch()}
        />
        <View className="flex-1" />
      </View>

      <View className="mb-4 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
        <Text className="text-xs leading-5" style={{ color: colors.textSecondary }}>
          Les vues ne sont pas encore séparées entre profil et publications : le serveur rend un
          total unique. Rien n’est estimé ici.
        </Text>
      </View>
    </PartnerPage>
  );
}
