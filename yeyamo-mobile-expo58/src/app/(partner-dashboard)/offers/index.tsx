import { useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { ActivityIndicator, FlatList, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { PartnerOfferCard } from '@/components/partner-offers/PartnerOfferCard';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import { usePartnerOffers } from '@/features/partner-offers/usePartnerOffers';
import { useThemeStore } from '@/features/theme/theme.store';
import { getUserMessage } from '@/services/api/errors';
import type { OfferScope } from '@/features/partner-offers/partner-offers.types';

function getTabs(translate: ReturnType<typeof useTypedT>): { scope: OfferScope; label: string; empty: string }[] {
  return [
  { scope: 'active', label: translate('partner.currentlyActive'), empty: translate('partner.noActiveOffersPublishOneToReceive') },
  { scope: 'draft', label: translate('partner.drafts'), empty: translate('partner.noDraftsOffersYouStartCreatingWill') },
  { scope: 'past', label: translate('partner.past'), empty: translate('partner.noPastOffers') },
];
}

export default function PartnerOffersScreen() {
  const translate = useTypedT();
  const TABS = getTabs(translate);
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const insets = useSafeAreaInsets();
  const [scope, setScope] = useState<OfferScope>('active');
  const profile = usePartnerProfile();
  const offers = usePartnerOffers(scope);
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
          <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{translate('partner.myActivitiesAndTables')}</Text>
          <Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('partner.timeSlotsBookingsAndAttendance')}</Text>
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
            {translate('partner.yourPartnerAccountIsSuspendedYouCan2')}
          </Text>
        </View>
      ) : null}

      <FlatList
        data={offers.data ?? []}
        keyExtractor={(item) => item.id}
        contentContainerStyle={{ paddingHorizontal: 16, paddingBottom: insets.bottom + 96 }}
        refreshing={offers.isRefetching}
        onRefresh={() => void offers.refetch()}
        renderItem={({ item }) => (
          <PartnerOfferCard offer={item} onPress={() => router.push(`/(partner-dashboard)/offers/${item.id}`)} />
        )}
        ListEmptyComponent={
          offers.isPending ? (
            <ActivityIndicator className="mt-12" color={colors.primary} />
          ) : offers.isError ? (
            <View className="mt-12 items-center px-6">
              <Text className="text-center text-sm" style={{ color: colors.textSecondary }}>
                {getUserMessage(offers.error)}
              </Text>
              <View className="mt-4 w-48">
                <Button label={translate('common.retry')} variant="outline" onPress={() => void offers.refetch()} />
              </View>
            </View>
          ) : (
            <View className="mt-12 items-center px-6">
              <Icon library="feather" name="calendar" size={30} color={colors.textMuted} />
              <Text className="mt-3 text-center text-sm" style={{ color: colors.textSecondary }}>{tab.empty}</Text>
              {!suspended ? (
                <View className="mt-5 w-60">
                  <Button label={translate('partner.createAnOffer')} onPress={() => router.push('/(partner-dashboard)/offers/create')} />
                </View>
              ) : null}
            </View>
          )
        }
      />

      {!suspended ? (
        <TouchableOpacity
          onPress={() => router.push('/(partner-dashboard)/offers/create')}
          accessibilityRole="button"
          accessibilityLabel={translate('partner.createAnOffer')}
          className="absolute right-5 flex-row items-center gap-2 px-4"
          style={{ bottom: insets.bottom + 20, minHeight: 48, borderRadius: 12, backgroundColor: colors.primary }}
        >
          <Icon library="feather" name="plus" size={19} color="#FFFFFF" />
          <Text className="text-sm font-bold text-white">{translate('partner.createAnOffer')}</Text>
        </TouchableOpacity>
      ) : null}
    </SafeScreen>
  );
}
