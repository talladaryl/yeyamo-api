import { useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { ActivityIndicator, FlatList, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { PartnerEventCard } from '@/components/partner-events/PartnerEventCard';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import { usePartnerEvents } from '@/features/partner-events/usePartnerEvents';
import { useThemeStore } from '@/features/theme/theme.store';
import { getUserMessage } from '@/services/api/errors';
import type { PartnerEventScope } from '@/features/partner-events/partner-events.types';

function getTabs(translate: ReturnType<typeof useTypedT>): { scope: PartnerEventScope; label: string; empty: string }[] {
  return [
  { scope: 'upcoming', label: translate('profile.upcoming'), empty: translate('partner.noUpcomingEvents') },
  { scope: 'draft', label: translate('partner.drafts'), empty: translate('partner.noDraftsEventsYouStartCreatingWill') },
  { scope: 'past', label: translate('profile.past'), empty: translate('partner.noPastEvents') },
];
}

export default function PartnerEventsScreen() {
  const translate = useTypedT();
  const TABS = getTabs(translate);
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const insets = useSafeAreaInsets();
  const [scope, setScope] = useState<PartnerEventScope>('upcoming');
  const profile = usePartnerProfile();
  const events = usePartnerEvents(scope);
  const tab = TABS.find((item) => item.scope === scope)!;
  const suspended = profile.data?.status === 'SUSPENDED';

  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-3 pt-2">
        <TouchableOpacity
          onPress={() => (router.canGoBack() ? router.back() : router.replace('/(partner-dashboard)/dashboard'))}
          className="mr-3 h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
          accessibilityRole="button"
          accessibilityLabel={translate('common.back')}
        >
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        <View className="flex-1">
          <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{translate('partner.myEvents')}</Text>
          <Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('partner.createPublishAndTrackSales')}</Text>
        </View>
      </View>

      <View className="flex-row gap-2 px-4 pb-3">
        {TABS.map((item) => {
          const selected = item.scope === scope;
          return (
            <TouchableOpacity
              key={item.scope}
              onPress={() => setScope(item.scope)}
              accessibilityRole="tab"
              accessibilityState={{ selected }}
              className="px-3.5"
              style={{
                minHeight: 38,
                justifyContent: 'center',
                borderRadius: 12,
                borderWidth: 1,
                borderColor: selected ? colors.primary : colors.border,
                backgroundColor: selected ? colors.accentSoft : colors.card,
              }}
            >
              <Text className="text-xs font-bold" style={{ color: selected ? colors.primary : colors.text }}>
                {item.label}
              </Text>
            </TouchableOpacity>
          );
        })}
      </View>

      {suspended ? (
        <View className="mx-4 mb-3 p-3" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
          <Text className="text-xs" style={{ color: colors.danger }}>
            {translate('partner.yourPartnerAccountIsSuspendedYouCan')}
          </Text>
        </View>
      ) : null}

      <FlatList
        data={events.data ?? []}
        keyExtractor={(item) => item.id}
        contentContainerStyle={{ paddingHorizontal: 16, paddingBottom: insets.bottom + 96 }}
        refreshing={events.isRefetching}
        onRefresh={() => void events.refetch()}
        renderItem={({ item }) => (
          <PartnerEventCard event={item} onPress={() => router.push(`/(partner-dashboard)/events/${item.id}`)} />
        )}
        ListEmptyComponent={
          events.isPending ? (
            <ActivityIndicator className="mt-12" color={colors.primary} />
          ) : events.isError ? (
            <View className="mt-12 items-center px-6">
              <Text className="text-center text-sm" style={{ color: colors.textSecondary }}>
                {getUserMessage(events.error)}
              </Text>
              <View className="mt-4 w-48">
                <Button label={translate('common.retry')} variant="outline" onPress={() => void events.refetch()} />
              </View>
            </View>
          ) : (
            <View className="mt-12 items-center px-6">
              <Icon library="feather" name="calendar" size={30} color={colors.textMuted} />
              <Text className="mt-3 text-center text-sm" style={{ color: colors.textSecondary }}>{tab.empty}</Text>
              {!suspended ? (
                <View className="mt-5 w-60">
                  <Button label={translate('partner.createAnEvent')} onPress={() => router.push('/(partner-dashboard)/events/create')} />
                </View>
              ) : null}
            </View>
          )
        }
      />

      {!suspended ? (
        <TouchableOpacity
          onPress={() => router.push('/(partner-dashboard)/events/create')}
          accessibilityRole="button"
          accessibilityLabel={translate('partner.createAnEvent')}
          className="absolute right-5 flex-row items-center gap-2 px-4"
          style={{
            bottom: insets.bottom + 20,
            minHeight: 48,
            borderRadius: 12,
            backgroundColor: colors.primary,
          }}
        >
          <Icon library="feather" name="plus" size={19} color="#FFFFFF" />
          <Text className="text-sm font-bold text-white">{translate('partner.createAnEvent')}</Text>
        </TouchableOpacity>
      ) : null}
    </SafeScreen>
  );
}
