import { useMemo, useState } from 'react';
import { Text, TouchableOpacity, View } from 'react-native';
import { StatusBar } from 'expo-status-bar';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useRouter } from 'expo-router';
import { VerticalFeedList } from '@/components/feed/VerticalFeedList';
import { Icon } from '@/components/ui/Icon';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/ViewStates';
import { useFeed } from '@/features/feed/useFeed';
import { isSponsoredFeedItem, type FeedAudience, type FeedItem } from '@/features/feed/types';
import { useAuthStore } from '@/features/auth/auth.store';
import { traceFeedRuntime } from '@/features/social/social.runtime-trace';
import { useFollowing } from '@/features/social/useSocial';

function deduplicateFeed(items: FeedItem[]) {
  const seen = new Set<string>();
  return items.filter((item) => {
    const key = `${isSponsoredFeedItem(item) ? 'sponsored' : 'post'}:${String(item.id)}`;
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

export default function FeedScreen() {
  const router = useRouter();
  const isHydrated = useAuthStore((state) => state.isHydrated);
  const isAuthenticated = useAuthStore((state) => state.isAuthenticated);
  const [audience, setAudience] = useState<FeedAudience>('FOR_YOU');
  const feed = useFeed(audience);
  const following = useFollowing(audience === 'FOLLOWING');

  const posts = useMemo<FeedItem[]>(() => {
    return deduplicateFeed(feed.data?.pages.flatMap((page) => page.data) ?? []);
  }, [feed.data]);

  // The audience switcher lives in the header below. Returning early for the
  // loading, error and empty states used to drop that header, which left an
  // account following nobody with no way back to "Pour vous". The header is
  // therefore rendered in every feed state and only the body varies.
  if (!isHydrated || !isAuthenticated) {
    return <View className="flex-1 bg-black"><StatusBar style="light" /><LoadingState label="Chargement de votre feed…" /></View>;
  }

  const followsNobody = audience === 'FOLLOWING' && following.data?.length === 0;
  const emptyTitle = followsNobody ? 'Vous ne suivez encore personne.' : audience === 'FOLLOWING' ? 'Aucune publication de vos abonnements' : 'Aucune publication pour le moment';
  const emptyMessage = followsNobody ? 'Suivez des profils pour retrouver ici leurs prochaines publications.' : audience === 'FOLLOWING' ? 'Les comptes que vous suivez n’ont pas encore publié de contenu visible.' : 'Explorez Yeyamo ou revenez un peu plus tard.';

  return <View className="flex-1 bg-black">
    <StatusBar style="light" />
    {feed.isLoading
      ? <LoadingState label="Chargement de votre feed…" />
      : feed.isError && posts.length === 0
        ? <ErrorState title="Impossible de charger le feed" message={feed.error.message} retry={() => void feed.refetch()} />
        : posts.length === 0
          ? <EmptyState title={emptyTitle} message={emptyMessage} />
          : <VerticalFeedList
              posts={posts}
              onEndReached={() => { if (feed.hasNextPage && !feed.isFetchingNextPage) void feed.fetchNextPage(); }}
              onRefresh={() => void feed.refetch()}
              refreshing={feed.isRefetching && !feed.isFetchingNextPage}
              isFetchingNextPage={feed.isFetchingNextPage}
              nextPageError={feed.isFetchNextPageError ? feed.error.message : null}
              onRetryNextPage={() => void feed.fetchNextPage()}
            />}

    <SafeAreaView pointerEvents="box-none" edges={['top']} className="absolute left-0 right-0 top-0 z-20">
      <View pointerEvents="box-none" className="h-16 flex-row items-center justify-between px-4">
        <View pointerEvents="box-none" className="absolute left-0 right-0 items-center">
          <View className="flex-row items-center rounded-full bg-black/35 p-1" accessibilityRole="tablist">
            {([
              ['FOR_YOU', 'Pour vous'],
              ['FOLLOWING', 'Abonnements'],
            ] as const).map(([mode, label]) => {
              const active = audience === mode;
              return <TouchableOpacity
                key={mode}
                onPress={() => {
                  setAudience(mode);
                  traceFeedRuntime('FEED_MODE_CHANGED', { flow: 'feed', mode });
                }}
                className={`rounded-full px-3 py-2 ${active ? 'bg-white/25' : ''}`}
                accessibilityRole="tab"
                accessibilityState={{ selected: active }}
                accessibilityLabel={label}
              ><Text className={`text-xs ${active ? 'font-extrabold text-white' : 'font-semibold text-white/75'}`}>{label}</Text></TouchableOpacity>;
            })}
          </View>
        </View>
        <View />
        <View className="flex-row items-center gap-2">
          <TouchableOpacity onPress={() => void feed.refetch()} className="h-11 w-11 items-center justify-center" activeOpacity={0.75} accessibilityLabel="Actualiser le feed"><Icon name="refresh" size={24} color="#FFFFFF" /></TouchableOpacity>
          <TouchableOpacity onPress={() => router.push('/(explore)/search')} className="h-11 w-11 items-center justify-center" activeOpacity={0.75} accessibilityLabel="Rechercher"><Icon name="search" size={27} color="#FFFFFF" /></TouchableOpacity>
          <TouchableOpacity onPress={() => router.push('/(social-graph)/passport')} className="h-11 w-11 items-center justify-center rounded-full border border-white/70 bg-[#EF4444]" style={{ shadowColor: '#000000', shadowOpacity: 0.35, shadowRadius: 5, elevation: 5 }} activeOpacity={0.8} accessibilityLabel="Ouvrir le Passport Yeyamo"><Icon name="id-card-outline" size={23} color="#FFFFFF" /></TouchableOpacity>
        </View>
      </View>
    </SafeAreaView>
  </View>;
}
