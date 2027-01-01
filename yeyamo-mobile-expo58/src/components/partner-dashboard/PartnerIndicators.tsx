import { useTypedT } from '@/features/language/useT';
import { Text, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { formatAmount, formatCount } from '@/features/partner-dashboard/dashboard-metrics';
import type { PartnerDashboardSummary } from '@/features/partner-dashboard/partner.api';

/**
 * Les indicateurs du tableau de bord partenaire (G4 R76).
 *
 * <p><strong>Ce qui ne figure pas ici, et pourquoi.</strong> « Vues de vos
 * lieux et de vos événements » est absent : aucun événement de domaine ne porte
 * une vue de lieu ni d'événement — il n'existe aucun `place.viewed` ni
 * `event.viewed` dans les quarante modules, et aucune colonne de comptage côté
 * place-service ou event-service. Ce chiffre ne peut donc pas être calculé de
 * façon fiable, et un « 0 » affirmerait que personne n'a regardé. Il est retiré
 * de l'écran, pas affiché à zéro.</p>
 *
 * <p>Chaque libellé dit ce qu'il compte : « Vues de vos publications », et non
 * « Vues » ; « Entrées scannées », et non « Check-ins ».</p>
 */
export function PartnerIndicators({
  summary,
  isLoading,
}: {
  summary: PartnerDashboardSummary | undefined;
  isLoading: boolean;
}) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);

  return (
    <View
      className="mx-5 mt-4 rounded-2xl border p-4"
      style={{ backgroundColor: colors.card, borderColor: colors.border }}
    >
      <View className="mb-1 flex-row items-center justify-between">
        <Text className="text-base font-extrabold" style={{ color: colors.text }}>
          {translate('partner.yourNumbers')}
        </Text>
        <Text className="text-[11px]" style={{ color: colors.textSecondary }}>
          {summary ? translate('partner.lastV0Days', { v0: String(summary.periodDays) }) : translate('partner.last30Days')}
        </Text>
      </View>
      <Text className="mb-4 text-[11px]" style={{ color: colors.textMuted }}>
        {translate('partner.doualaTime')}
      </Text>

      {/*
        * « Spectateurs uniques », et pas « vues » tout court :
        * `InteractionCommandService.recordPostView` n'emet l'evenement que si
        * `(post_id, viewer_id)` n'existe pas encore. Une meme personne qui
        * rouvre la publication dix fois compte UNE fois, pour toujours. Le
        * libelle doit dire ce qu'il compte.
        */}
      <Indicator
        icon="eye-outline"
        label={translate('partner.postViews')}
        detail={translate('partner.uniqueViewers')}
        value={formatCount(summary?.postViews)}
        isLoading={isLoading}
      />

      <Indicator
        icon="calendar-outline"
        label={translate('partner.confirmedBookings')}
        value={formatCount(summary?.confirmedBookings)}
        detail={
          summary
            ? translate('partner.v0GuestV1V2DueOnSite', { v0: String(formatCount(summary.bookedGuests)), v1: String(summary.bookedGuests > 1 ? 's' : ''), v2: String(formatAmount(summary.amountDueOnSite)) })
            : undefined
        }
        isLoading={isLoading}
      />

      <Indicator
        icon="ticket-outline"
        label={translate('partner.ticketsIssued')}
        value={formatCount(summary?.ticketsIssued)}
        isLoading={isLoading}
      />

      <Indicator
        icon="checkmark-done-outline"
        label={translate('partner.scannedEntries')}
        detail={translate('partner.bookingsAndTickets')}
        value={formatCount(summary?.scannedEntries)}
        isLoading={isLoading}
        last
      />
    </View>
  );
}

function Indicator({
  icon,
  label,
  value,
  detail,
  isLoading,
  last = false,
}: {
  icon: string;
  label: string;
  value: string;
  detail?: string;
  isLoading: boolean;
  last?: boolean;
}) {
  const colors = useThemeStore((state) => state.colors);
  /*
   * Pendant le chargement, le tiret, jamais un zéro : un zéro affiché serait
   * lu comme une mesure, alors que rien n'est encore mesuré. C'est la même
   * règle que `formatCount`.
   */
  const shown = isLoading ? '—' : value;

  return (
    <View
      className="flex-row items-center py-3"
      style={{ borderBottomWidth: last ? 0 : 1, borderColor: colors.border }}
      accessibilityLabel={detail ? `${label} : ${shown}. ${detail}` : `${label} : ${shown}`}
    >
      <View
        className="h-10 w-10 items-center justify-center rounded-xl"
        style={{ backgroundColor: colors.surface }}
      >
        <Icon name={icon} size={19} color={colors.primary} />
      </View>
      <View className="ml-3 flex-1">
        <Text className="text-sm font-semibold" style={{ color: colors.text }}>
          {label}
        </Text>
        {detail ? (
          <Text className="mt-0.5 text-[11px]" style={{ color: colors.textSecondary }}>
            {detail}
          </Text>
        ) : null}
      </View>
      <Text className="text-xl font-extrabold" style={{ color: colors.text }}>
        {shown}
      </Text>
    </View>
  );
}
