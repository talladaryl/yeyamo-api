import { useTypedT } from '@/features/language/useT';
import { FlatList, Text, TouchableOpacity, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { useRouter } from 'expo-router';
import { Button } from '@/components/ui/Button';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/ViewStates';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { useExplorerFavorites } from '@/features/interactions/generic-interactions.hooks';
import type { GenericInteraction } from '@/features/interactions/generic-interactions.api';
import { useThemeStore } from '@/features/theme/theme.store';

function getTargetLabel(translate: ReturnType<typeof useTypedT>): Record<GenericInteraction['targetType'], string> {
  return { POST: translate('create.publication'), PLACE: translate('create.location'), EVENT: translate('create.event'), ACTIVITY: translate('auth.partnerScreen.activity'), EXPERIENCE: translate('experiences.header'), ARTWORK: translate('explore.trendTypes.artwork'), CULTURE_CONTENT: translate('explore.detail.culturalContent'), ARTISAN: translate('auth.businessTypes.ARTISAN') };
}

function destinationForFavorite(favorite: GenericInteraction): string | null {
  if (favorite.targetType === 'PLACE') return `/(places)/${favorite.targetId}`;
  if (favorite.targetType === 'EVENT') return `/(events)/${favorite.targetId}`;
  if (favorite.targetType === 'EXPERIENCE') return `/(experiences)/${favorite.targetId}`;
  if (favorite.targetType === 'CULTURE_CONTENT') return `/(explore)/culture/${favorite.targetId}`;
  return null;
}

export default function FavoritesScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const favorites = useExplorerFavorites();
  const items = favorites.data?.pages.flatMap((page) => page.content) ?? [];
  return <SafeScreen><View className="flex-row items-center justify-between border-b px-4 py-3" style={{ borderColor: colors.border }}><TouchableOpacity onPress={() => router.back()} className="-ml-2 p-2" accessibilityRole="button" accessibilityLabel={translate('common.back')}><Ionicons name="chevron-back" size={24} color={colors.text} /></TouchableOpacity><Text className="text-xl font-bold" style={{ color: colors.text }}>{translate('profile.myFavorites')}</Text><View className="w-10" /></View>{favorites.isPending ? <LoadingState /> : favorites.isError ? <ErrorState title={translate('profile.couldntLoadFavorites')} retry={() => void favorites.refetch()} /> : !items.length ? <EmptyState title={translate('profile.noFavorites')} message={translate('profile.addPlacesEventsOrPostsToYour')} icon={<Ionicons name="bookmark-outline" size={64} color={colors.textMuted} />} /> : <FlatList data={items} keyExtractor={(item) => item.id} contentContainerStyle={{ padding: 16, paddingBottom: 28 }} renderItem={({ item }) => <FavoriteItem item={item} onPress={() => { const destination = destinationForFavorite(item); if (destination) router.push(destination as never); }} />} ListFooterComponent={favorites.hasNextPage ? <View className="mt-3"><Button label={translate('profile.loadMore')} variant="secondary" onPress={() => void favorites.fetchNextPage()} isLoading={favorites.isFetchingNextPage} /></View> : null} />}</SafeScreen>;
}

function FavoriteItem({ item, onPress }: { item: GenericInteraction; onPress: () => void }) {
  const translate = useTypedT();
  const TARGET_LABEL = getTargetLabel(translate);
  const colors = useThemeStore((state) => state.colors);
  const destination = destinationForFavorite(item);
  return <TouchableOpacity disabled={!destination} onPress={onPress} className="mb-3 flex-row items-center rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border, opacity: destination ? 1 : 0.72 }} accessibilityRole={destination ? 'button' : undefined} accessibilityLabel={destination ? translate('profile.openFavoriteV0', { v0: String(TARGET_LABEL[item.targetType]) }) : undefined}><View className="h-11 w-11 items-center justify-center rounded-xl" style={{ backgroundColor: `${colors.primary}18` }}><Ionicons name="bookmark" size={21} color={colors.primary} /></View><View className="ml-3 flex-1"><Text className="font-bold" style={{ color: colors.text }}>{TARGET_LABEL[item.targetType]}</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }} numberOfLines={1}>{item.targetId}</Text></View>{destination ? <Ionicons name="chevron-forward" size={20} color={colors.textMuted} /> : null}</TouchableOpacity>;
}
