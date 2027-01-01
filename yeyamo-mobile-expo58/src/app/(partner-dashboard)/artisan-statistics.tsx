import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { ActivityIndicator, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useQuery } from '@tanstack/react-query';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { partnerApi, type ArtisanAnalytics } from '@/features/partner-dashboard/partner.api';
import { useThemeStore } from '@/features/theme/theme.store';
import { useState } from 'react';

const periods = [7, 30, 90] as const;

export default function ArtisanStatistics() {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const [period, setPeriod] = useState<7 | 30 | 90>(30);
  const analytics = useQuery({ queryKey: ['artisan-analytics', period], queryFn: () => partnerApi.artisanAnalytics(period) });
  return <SafeScreen><ScrollView contentContainerStyle={{ padding: 20, paddingBottom: 40 }}>
    <View className="flex-row items-center"><Icon name="stats-chart-outline" size={28} color={colors.text} /><Text className="ml-2 text-2xl font-extrabold" style={{ color: colors.text }}>{translate('partner.artisanAnalytics')}</Text></View>
    <Text className="mt-2 text-sm" style={{ color: colors.textSecondary }}>{translate('partner.basedOnActualAnalyticsData')}</Text>
    <View className="mt-5 flex-row gap-2">{periods.map((value) => <TouchableOpacity key={value} onPress={() => setPeriod(value)} className="rounded-full px-4 py-2" style={{ backgroundColor: value === period ? colors.primary : colors.elevated }}><Text className="font-semibold" style={{ color: value === period ? '#FFFFFF' : colors.text }}>{value} {translate('partner.days')}</Text></TouchableOpacity>)}</View>
    {analytics.isLoading ? <View className="mt-16 items-center"><ActivityIndicator color={colors.primary} /></View> : null}
    {analytics.isError ? <View className="mt-16 items-center"><Text className="text-center" style={{ color: colors.textSecondary }}>{translate('partner.statisticsAreCurrentlyUnavailable')}</Text></View> : null}
    {analytics.data ? <AnalyticsContent analytics={analytics.data} /> : null}
  </ScrollView></SafeScreen>;
}

function AnalyticsContent({ analytics }: { analytics: ArtisanAnalytics }) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const metric = (label: string, value: number | null, suffix = '') => <View key={label} className="w-[48%] rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}><Text className="text-xs" style={{ color: colors.textSecondary }}>{label}</Text><Text className="mt-2 text-xl font-extrabold" style={{ color: colors.text }}>{value == null ? translate('partner.unavailable') : `${localized.formatNumber(value)}${suffix}`}</Text></View>;
  if (!analytics.dataAvailable) return <View className="mt-14 items-center"><Text className="text-center text-base font-bold" style={{ color: colors.text }}>{translate('partner.noAnalyticsForThisPeriod')}</Text><Text className="mt-2 text-center" style={{ color: colors.textSecondary }}>{translate('partner.valuesWillAppearOnceAnalyticsDataArrives')}</Text></View>;
  return <View className="mt-6"><View className="flex-row flex-wrap justify-between gap-y-3">{metric(translate('partner.views'), analytics.totalViews)}{metric(translate('partner.sales'), analytics.totalSales)}{metric(translate('profile.newFollowers'), analytics.newFollowers)}{metric(translate('partner.revenue2'), analytics.revenue, '')}</View><Text className="mt-7 text-lg font-bold" style={{ color: colors.text }}>{translate('partner.dailyTrends')}</Text>{analytics.dailyKpis.map((row) => <View key={row.date} className="mt-3 flex-row justify-between rounded-xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.card }}><Text style={{ color: colors.text }}>{localized.formatDate(new Date(`${row.date}T12:00:00`))}</Text><Text style={{ color: colors.textSecondary }}>{row.totalViews == null ? translate('partner.viewsUnavailable') : translate('partner.v0Views', { v0: String(localized.formatNumber(row.totalViews)) })}</Text></View>)}</View>;
}
