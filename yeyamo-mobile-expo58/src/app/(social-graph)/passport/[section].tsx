import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { ActivityIndicator, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams } from 'expo-router';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Icon } from '@/components/ui/Icon';
import { AnimatedProgressBar } from '@/components/social-graph/AnimatedProgressBar';
import { AnimatedCard, PassportPage } from '@/components/social-graph/PassportPage';
import {
  passportApi,
  passportKeys,
  usePassportHistory,
  usePassportLeaderboard,
  usePassportMissions,
  usePassportRewards,
  usePassportStamps,
  usePassportSummary,
} from '@/features/social-graph/passport.api';
import type { PassportSection } from '@/features/social-graph/passport.types';
import { useThemeStore } from '@/features/theme/theme.store';

function getMeta(translate: ReturnType<typeof useTypedT>): Record<PassportSection, { title: string; subtitle: string }> {
  return {
  titles: { title: translate('social.titles'), subtitle: translate('social.titlesArentAvailableYet') },
  statistics: { title: translate('social.statistics'), subtitle: translate('social.yourProgressAsConfirmedByYeyamo') },
  timeline: { title: translate('social.xpHistory'), subtitle: translate('social.yourLatestRecordedEarnings') },
  missions: { title: translate('social.challenges'), subtitle: translate('social.yourCurrentMissionProgress') },
  collections: { title: translate('social.stamps'), subtitle: translate('social.destinationsRecordedInYourPassport') },
  leaderboard: { title: translate('social.leaderboard'), subtitle: translate('social.globalRankingsCalculatedByYeyamo') },
  rewards: { title: translate('social.rewards'), subtitle: translate('social.rewardsGrantedByYeyamo') },
};
}

export default function PassportSectionScreen() {
  const translate = useTypedT();
  const META = getMeta(translate);
  const { section } = useLocalSearchParams<{ section: string }>();
  const key = (section && section in META ? section : 'statistics') as PassportSection;
  const meta = META[key];
  const summary = usePassportSummary();
  const history = usePassportHistory();
  const missions = usePassportMissions();
  const stamps = usePassportStamps();
  const leaderboard = usePassportLeaderboard();
  const rewards = usePassportRewards();

  const selected = key === 'statistics' ? summary : key === 'timeline' ? history : key === 'missions' ? missions : key === 'collections' ? stamps : key === 'leaderboard' ? leaderboard : key === 'rewards' ? rewards : summary;
  if (selected.isLoading) return <PassportPage title={meta.title} subtitle={meta.subtitle}><View className="py-12"><ActivityIndicator /></View></PassportPage>;
  if (selected.isError) return <PassportPage title={meta.title} subtitle={meta.subtitle}><Failure retry={() => void selected.refetch()} /></PassportPage>;

  return <PassportPage title={meta.title} subtitle={meta.subtitle}>{key === 'statistics' ? <Statistics /> : key === 'timeline' ? <Timeline /> : key === 'missions' ? <Missions /> : key === 'collections' ? <Stamps /> : key === 'leaderboard' ? <Leaderboard /> : key === 'rewards' ? <Rewards /> : <UnsupportedTitles />}</PassportPage>;
}

function Statistics() {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const { data } = usePassportSummary();
  if (!data) return null;
  const rows = [[translate('social.totalXp2'), data.totalXp], [translate('experiences.level'), data.level], [translate('social.currentStreak'), data.currentStreak], [translate('social.bestStreak'), data.longestStreak], [translate('social.yourBadges'), data.earnedBadgesCount], [translate('social.stamps'), data.passportStampsCount]];
  return <View className="flex-row flex-wrap justify-between">{rows.map(([label, value], index) => <AnimatedCard key={String(label)} index={index} className="mb-3 w-[48.5%] p-4"><Text className="text-2xl font-extrabold" style={{ color: colors.text }}>{localized.formatNumber(Number(value))}</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{label}</Text></AnimatedCard>)}</View>;
}

function Timeline() {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const { data } = usePassportHistory();
  const entries = data?.content ?? [];
  if (!entries.length) return <Empty title={translate('social.noXpEarnedYet')} />;
  return <View>{entries.map((entry, index) => <AnimatedCard key={entry.id} index={index} className="mb-3 p-4"><View className="flex-row items-center"><View className="h-10 w-10 items-center justify-center rounded-full bg-[#FEE2E2]"><Icon name="flash" size={19} color={colors.primary} /></View><View className="ml-3 flex-1"><Text className="font-bold" style={{ color: colors.text }}>{entry.reason}</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{localized.formatDateTime(new Date(entry.occurredAt))}</Text></View><Text className="font-extrabold" style={{ color: entry.points >= 0 ? '#16A34A' : colors.primary }}>{entry.points >= 0 ? '+' : ''}{entry.points} XP</Text></View></AnimatedCard>)}</View>;
}

function Missions() {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const { data } = usePassportMissions();
  if (!data?.length) return <Empty title={translate('social.noMissionsAvailable')} />;
  return <View>{data.map((mission, index) => <AnimatedCard key={mission.id} index={index} className="mb-3 p-4"><Text className="text-base font-extrabold" style={{ color: colors.text }}>{mission.title}</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{mission.description}</Text>{mission.objectives.map((objective) => <View key={objective.id} className="mt-4"><View className="mb-1 flex-row justify-between"><Text className="text-xs" style={{ color: colors.text }}>{objective.label}</Text><Text className="text-xs" style={{ color: colors.textSecondary }}>{objective.current}/{objective.target}</Text></View><AnimatedProgressBar value={objective.target ? Math.min(100, Math.max(0, (objective.current / objective.target) * 100)) : 0} height={7} /></View>)}{mission.endsAt ? <Text className="mt-3 text-xs" style={{ color: colors.textSecondary }}>{translate('social.endsOn')} {localized.formatDate(new Date(mission.endsAt))}</Text> : null}<Text className="mt-4 text-xs font-bold text-[#F59E0B]">{mission.rewardAmount} XP · {mission.userStatus}</Text></AnimatedCard>)}</View>;
}

function Stamps() {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const { data } = usePassportStamps();
  if (!data?.length) return <Empty title={translate('social.noPassportStampsYet')} />;
  return <View>{data.map((stamp, index) => <AnimatedCard key={stamp.id} index={index} className="mb-3 flex-row items-center p-4"><View className="h-11 w-11 items-center justify-center rounded-xl bg-[#E0F2FE]"><Icon name="location" size={21} color="#0284C7" /></View><View className="ml-3 flex-1"><Text className="font-bold" style={{ color: colors.text }}>{translate('social.stampRecorded')}</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{translate('social.destinationReference')} {stamp.destinationId}</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{localized.formatDate(new Date(stamp.stampedAt))}</Text></View></AnimatedCard>)}</View>;
}

function Leaderboard() {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const { data } = usePassportLeaderboard();
  if (!data?.length) return <Empty title={translate('social.rankingsArentAvailableRightNow')} />;
  return <View>{data.map((entry, index) => <AnimatedCard key={entry.userId} index={index} className="mb-2 flex-row items-center p-3"><Text className="w-10 text-center font-extrabold text-[#EF4444]">#{entry.rank}</Text><View className="flex-1"><Text className="font-bold" style={{ color: colors.text }}>{translate('social.competitor')}</Text><Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('experiences.level')} {entry.level} {translate('social.reference')} {entry.userId}</Text></View><Text className="font-extrabold" style={{ color: colors.text }}>{localized.formatNumber(entry.totalXp)} XP</Text></AnimatedCard>)}</View>;
}

function Rewards() {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const client = useQueryClient();
  const { data } = usePassportRewards();
  const claim = useMutation({ mutationFn: passportApi.claimReward, onSuccess: () => void client.invalidateQueries({ queryKey: passportKeys.all }) });
  if (!data?.length) return <Empty title={translate('social.noRewardsYet')} />;
  return <View>{data.map((reward, index) => <AnimatedCard key={reward.id} index={index} className="mb-3 p-4"><Text className="font-extrabold" style={{ color: colors.text }}>{reward.title}</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{reward.code}</Text><View className="mt-3 flex-row items-center justify-between"><Text className="text-xs font-bold text-[#EF4444]">{reward.status}</Text>{reward.status === 'AVAILABLE' ? <TouchableOpacity disabled={claim.isPending} onPress={() => claim.mutate(reward.id)} className="rounded-full bg-[#EF4444] px-3 py-2"><Text className="text-xs font-bold text-white">{translate('social.claim')}</Text></TouchableOpacity> : null}</View></AnimatedCard>)}</View>;
}

function UnsupportedTitles() {
  const translate = useTypedT(); return <Empty title={translate('social.travelerTitlesArentAvailableYet')} />; }
function Empty({ title }: { title: string }) { const colors = useThemeStore((state) => state.colors); return <View className="items-center py-16"><Icon name="information-circle-outline" size={36} color={colors.textMuted} /><Text className="mt-3 text-center" style={{ color: colors.textSecondary }}>{title}</Text></View>; }
function Failure({ retry }: { retry: () => void }) {
  const translate = useTypedT(); const colors = useThemeStore((state) => state.colors); return <View className="items-center py-16"><Icon name="alert-circle-outline" size={36} color={colors.textMuted} /><Text className="mt-3 text-center" style={{ color: colors.textSecondary }}>{translate('social.couldntLoadThisData')}</Text><TouchableOpacity onPress={retry} className="mt-4 rounded-xl bg-[#EF4444] px-4 py-3"><Text className="font-bold text-white">{translate('common.retry')}</Text></TouchableOpacity></View>; }
