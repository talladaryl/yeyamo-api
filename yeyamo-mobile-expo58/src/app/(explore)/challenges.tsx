import { ActivityIndicator, FlatList, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { ListStateMessage } from '@/components/explore/ListStateMessage';
import { CultureChallengeCard } from '@/features/culture/components/CultureChallengeCard';
import { useChallenges } from '@/features/culture/culture.hooks';
import { useT } from '@/features/language/useT';

export default function ChallengesScreen() {
  const t = useT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const challenges = useChallenges();
  return <SafeScreen>
    <View className="flex-row items-center px-4 py-3">
      <TouchableOpacity onPress={() => router.back()} className="-ml-2 p-2" accessibilityLabel={t('common.back')}><Icon name="chevron-back" size={24} color={colors.text} /></TouchableOpacity>
      <Text className="ml-2 text-2xl font-extrabold" style={{ color: colors.text }}>{t('explore.lists.challengesTitle')}</Text>
    </View>
    {challenges.isLoading ? <View className="flex-1 items-center justify-center"><ActivityIndicator color={colors.primary} /></View> : <FlatList
      data={challenges.data?.content ?? []}
      keyExtractor={(item) => item.id}
      contentContainerStyle={{ padding: 16 }}
      renderItem={({ item }) => <View className="mb-3"><CultureChallengeCard challenge={item} onPress={() => router.push(`/(explore)/challenges/${item.id}`)} /></View>}
      ListEmptyComponent={<ListStateMessage isError={challenges.isError} onRetry={() => void challenges.refetch()} emptyLabel={t('explore.lists.noChallenge')} errorLabel={t('explore.lists.challengesLoadFailed')} icon="trophy-outline" />}
    />}
  </SafeScreen>;
}
