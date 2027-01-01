import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/ViewStates';
import { Icon } from '@/components/ui/Icon';
import { useAdventurePlans, useDeleteAdventurePlan } from '@/features/explore/adventure.hooks';
import { useAdventureAvailability } from '@/features/explore/adventure.availability';
import type { AdventurePlanSummary } from '@/features/explore/adventure.types';
import { useThemeStore } from '@/features/theme/theme.store';

function getPartyLabels(translate: ReturnType<typeof useTypedT>) {
  return { SOLO: translate('adventure.partySolo'), FAMILY: translate('adventure.partyFamilyLabel'), FRIENDS: translate('adventure.partyFriendsLabel'), COUPLE: translate('adventure.partyCoupleLabel') } as const;
}

function formatDate(value: string) {
  const [year, month, day] = value.split('-').map(Number);
  return localized.formatDate(new Date(year, month - 1, day, 12));
}

export default function PlanningsScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const plansQuery = useAdventurePlans();
  const { availability: adventureAvailability } = useAdventureAvailability();
  const deletePlan = useDeleteAdventurePlan();
  const plans = plansQuery.data?.pages.flatMap((page) => page.content) ?? [];

  const removePlan = (plan: AdventurePlanSummary) => {
    Alert.alert(translate('profile.deleteThisPlan'), translate('profile.thisWillPermanentlyDeleteTheSavedPlan'), [
      { text: translate('common.cancel'), style: 'cancel' },
      { text: translate('common.delete'), style: 'destructive', onPress: () => void deletePlan.mutateAsync(plan.id).catch(() => Alert.alert(translate('chat.couldntDelete'), translate('profile.couldntDeleteThePlanTryAgain'))) },
    ]);
  };

  return <SafeScreen>
    <View className="flex-row items-center border-b px-4 py-3" style={{ borderColor: colors.border }}>
      <TouchableOpacity onPress={() => router.back()} className="-ml-2 h-11 w-11 items-center justify-center" accessibilityRole="button" accessibilityLabel={translate('common.back')}><Icon name="chevron-back" size={24} color={colors.text} /></TouchableOpacity>
      <View className="ml-2 flex-1"><Text className="text-xl font-extrabold" style={{ color: colors.text }}>{translate('profile.manageYourPlans')}</Text><Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>{translate('profile.yourSavedAdventures')}</Text></View>
    </View>
    {plansQuery.isPending ? <LoadingState label={translate('profile.loadingYourPlans')} /> : null}
    {/*
      T2-B 5.2. Un service absent n'est pas une panne a reessayer : tant que
      recommendation-service ne repond pas, « Reessayer » ne pouvait rien
      changer. On le dit alors sans bouton, et l'erreur reelle garde le sien.
    */}
    {plansQuery.isError && adventureAvailability === 'absent'
      ? <View className="flex-1 px-6"><EmptyState title={translate('adventure.unavailable')} message={translate('adventure.unavailableMessage')} icon={<Icon name="compass-outline" size={56} color={colors.textMuted} />} /></View>
      : null}
    {plansQuery.isError && adventureAvailability !== 'absent' ? <ErrorState title={translate('partner.couldntLoad')} message={translate('profile.couldntLoadYourPlans')} retry={() => void plansQuery.refetch()} /> : null}
    {!plansQuery.isPending && !plansQuery.isError && !plans.length ? <View className="flex-1 px-6"><EmptyState title={translate('profile.noPlans')} message={translate('profile.createAnAdventureInExploreToSee')} icon={<Icon name="calendar-outline" size={56} color={colors.textMuted} />} /><Button label={translate('adventure.create')} onPress={() => router.replace('/(explore)/adventure')} /></View> : null}
    {plans.length ? <ScrollView contentContainerStyle={{ padding: 16, paddingBottom: 36 }} showsVerticalScrollIndicator={false}>{plans.map((plan) => <PlanCard key={plan.id} plan={plan} onOpen={() => router.push({ pathname: '/(explore)/adventure-plan', params: { planId: plan.id } })} onRemove={() => removePlan(plan)} deleting={deletePlan.isPending && deletePlan.variables === plan.id} />)}{plansQuery.hasNextPage ? <Button label={translate('profile.loadMore')} variant="secondary" onPress={() => void plansQuery.fetchNextPage()} isLoading={plansQuery.isFetchingNextPage} /> : null}</ScrollView> : null}
  </SafeScreen>;
}

function PlanCard({ plan, onOpen, onRemove, deleting }: { plan: AdventurePlanSummary; onOpen: () => void; onRemove: () => void; deleting: boolean }) {
  const translate = useTypedT();
  const partyLabels = getPartyLabels(translate);
  const colors = useThemeStore((state) => state.colors);
  return <View className="mb-3 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
    <TouchableOpacity onPress={onOpen} activeOpacity={0.8} accessibilityRole="button" accessibilityLabel={translate('profile.openScheduleForV0', { v0: String(formatDate(plan.startDate)) })}>
      <View className="flex-row"><View className="h-10 w-10 items-center justify-center rounded-xl" style={{ backgroundColor: `${colors.primary}18` }}><Icon name="calendar-outline" size={20} color={colors.primary} /></View><View className="ml-3 flex-1"><Text className="font-extrabold" style={{ color: colors.text }}>{plan.countryCode}</Text><Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{formatDate(plan.startDate)} — {formatDate(plan.endDate)}</Text><Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>{partyLabels[plan.partyType]} · {plan.itemCount} {plan.itemCount > 1 ? translate('profile.suggestions') : translate('profile.suggestion')}</Text></View><Icon name="chevron-forward" size={20} color={colors.textMuted} /></View>
    </TouchableOpacity>
    <View className="mt-4 flex-row border-t pt-3" style={{ borderColor: colors.border }}><TouchableOpacity onPress={onOpen} className="mr-5" accessibilityRole="button"><Text className="text-sm font-bold" style={{ color: colors.primary }}>{translate('profile.viewPlan')}</Text></TouchableOpacity><TouchableOpacity disabled={deleting} onPress={onRemove} accessibilityRole="button"><Text className="text-sm font-bold" style={{ color: deleting ? colors.textMuted : colors.textSecondary }}>{deleting ? translate('profile.deleting') : translate('common.delete')}</Text></TouchableOpacity></View>
  </View>;
}
