import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { ActivityIndicator, FlatList, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter, type Href } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { TicketTypeCard } from '@/components/partner-dashboard/ticketing/TicketTypeCard';
import { useEventTicketTypes, useTicketAnalytics } from '@/features/ticketing/useTicketing';
import { useThemeStore } from '@/features/theme/theme.store';
import { useV1Features } from '@/config/features';

const money = { format: localized.formatCompact };

export default function TicketsScreen() {
  const translate = useTypedT();
  const params = useLocalSearchParams<{ id?: string | string[] }>();
  const id = Array.isArray(params.id) ? params.id[0] ?? '' : params.id?.trim() ?? '';
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const features = useV1Features();
  const typesQuery = useEventTicketTypes(id);
  const analyticsQuery = useTicketAnalytics(id);
  const analytics = analyticsQuery.data;
  const route = (suffix: string) => router.push(`/(partner-dashboard)/event/${id}/${suffix}` as Href);
  const goBack = () => router.canGoBack() ? router.back() : router.replace('/(partner-dashboard)/events');
  const refresh = () => {
    void typesQuery.refetch();
    void analyticsQuery.refetch();
  };

  if (!id) {
    return <SafeScreen><Header onBack={goBack} /><State title={translate('partner.invalidEvent')} description={translate('partner.noEventIdProvided')} /></SafeScreen>;
  }

  if (typesQuery.isLoading && !typesQuery.data) {
    return <SafeScreen><Header onBack={goBack} /><View className="flex-1 items-center justify-center"><ActivityIndicator color={colors.primary} /><Text className="mt-3" style={{ color: colors.textSecondary }}>{translate('partner.loadingTicketing')}</Text></View></SafeScreen>;
  }

  return (
    <SafeScreen>
      <Header onBack={goBack} eventId={id} />
      <FlatList
        data={typesQuery.data ?? []}
        keyExtractor={(item) => item.id}
        renderItem={({ item }) => <TicketTypeCard ticket={item} />}
        contentContainerStyle={{ paddingHorizontal: 16, paddingBottom: 32, flexGrow: 1 }}
        refreshing={typesQuery.isRefetching || analyticsQuery.isRefetching}
        onRefresh={refresh}
        ListHeaderComponent={
          <>
            <View className="mt-2 flex-row flex-wrap gap-3">
              <Stat label={translate('partner.ticketsSold')} value={analytics ? String(analytics.ticketsSold) : '—'} />
              <Stat label={translate('partner.revenue')} value={analytics ? `${money.format(analytics.grossRevenue)} F` : '—'} />
              <Stat label={translate('partner.checkedInParticipants')} value={analytics ? String(analytics.checkedIn) : '—'} />
              <Stat label={translate('partner.checkInRate')} value={analytics ? `${analytics.attendanceRate} %` : '—'} />
            </View>
            {analyticsQuery.isError ? <Text className="mt-2 text-xs text-[#EF4444]">{translate('partner.statisticsAreTemporarilyUnavailable')}</Text> : null}
            <Text className="mb-3 mt-6 text-base font-extrabold" style={{ color: colors.text }}>{translate('partner.quickActions')}</Text>
            <View className="mb-2 flex-row flex-wrap gap-3">
              <QuickAction icon="add-circle-outline" label={translate('partner.createTicket')} onPress={() => route('ticket-create')} />
              {features.partnerTicketOrders ? <QuickAction icon="receipt-outline" label={translate('partner.orders')} onPress={() => route('ticket-orders')} /> : null}
              <QuickAction icon="scan-outline" label={translate('profile.scan')} onPress={() => route('ticket-scans')} />
              <QuickAction icon="people-outline" label={translate('partner.team')} onPress={() => route('staff')} />
              {features.partnerEventAnalytics ? <QuickAction icon="stats-chart-outline" label={translate('partner.insights')} onPress={() => route('analytics')} /> : null}
            </View>
            <Text className="mb-3 mt-4 text-base font-extrabold" style={{ color: colors.text }}>{translate('partner.ticketTypes')}</Text>
          </>
        }
        ListEmptyComponent={typesQuery.isError
          ? <State title={translate('partner.ticketTypesUnavailable')} description={typesQuery.error instanceof Error ? typesQuery.error.message : translate('partner.couldntLoadTickets')} action={translate('common.retry')} onPress={() => void typesQuery.refetch()} />
          : <State title={translate('partner.noTicketsCreated')} description={translate('partner.createTheFirstTicketTypeForThis')} action={translate('partner.createTicket')} onPress={() => route('ticket-create')} />}
      />
    </SafeScreen>
  );
}

function Header({ onBack, eventId }: { onBack: () => void; eventId?: string }) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return <View className="flex-row items-center px-4 pb-3 pt-2"><TouchableOpacity onPress={onBack} className="mr-3 h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}><Icon name="arrow-back" size={22} color={colors.text} /></TouchableOpacity><View className="flex-1"><Text className="text-xl font-extrabold" style={{ color: colors.text }}>{translate('partner.ticketing')}</Text><Text className="text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>{eventId ? translate('partner.eventV0', { v0: String(eventId) }) : translate('create.event')}</Text></View></View>;
}

function State({ title, description, action, onPress }: { title: string; description: string; action?: string; onPress?: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="items-center px-6 py-12"><Icon name="ticket-outline" size={36} color={colors.primary} /><Text className="mt-3 text-center font-bold" style={{ color: colors.text }}>{title}</Text><Text className="mt-2 text-center text-sm" style={{ color: colors.textSecondary }}>{description}</Text>{action && onPress ? <TouchableOpacity onPress={onPress} className="mt-4 rounded-xl bg-[#EF4444] px-4 py-3"><Text className="font-bold text-white">{action}</Text></TouchableOpacity> : null}</View>;
}

function Stat({ label, value }: { label: string; value: string }) {
  return <View className="w-[48%] rounded-xl bg-[#EF4444] p-4"><Text className="text-xs text-white/80">{label}</Text><Text className="mt-1 text-xl font-extrabold text-white">{value}</Text></View>;
}

function QuickAction({ icon, label, onPress }: { icon: string; label: string; onPress: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return <TouchableOpacity onPress={onPress} className="w-[48%] flex-row items-center rounded-xl border p-3" style={{ backgroundColor: colors.card, borderColor: colors.border }}><View className="h-9 w-9 items-center justify-center rounded-lg bg-[#FEE2E2]"><Icon name={icon} size={19} color={colors.primary} /></View><Text className="ml-2 flex-1 text-xs font-bold" style={{ color: colors.text }}>{label}</Text></TouchableOpacity>;
}
