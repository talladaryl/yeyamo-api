import { useState } from 'react';
import { ActivityIndicator, FlatList, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { EmptyState, ErrorState } from '@/components/ui/ViewStates';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePublicOffers } from '@/features/offers/useOffers';
import { OfferCard } from '@/components/offers/OfferCard';
import type { OfferKind } from '@/features/offers/offers.types';
import { useTypedT as useT } from '@/features/language/useT';

/*
 * T2c. La liste etait une CONSTANTE de module : ses libelles etaient figes a la
 * langue de la compilation. Elle devient une fabrique, et le `kind` -- la valeur
 * envoyee au serveur -- ne bouge pas.
 */
type Traducteur = ReturnType<typeof useT>;

function filters(t: Traducteur): { label: string; kind: OfferKind | null }[] {
  return [
    { label: t('offers.filterAll'), kind: null },
    { label: t('offers.activities'), kind: 'ACTIVITY' },
    { label: t('offers.filterTables'), kind: 'TABLE' },
  ];
}

export default function PublicOffersScreen() {
  const t = useT();
  const FILTERS = filters(t);
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const [kind, setKind] = useState<OfferKind | null>(null);
  const query = usePublicOffers(kind);
  const offers = query.data?.pages.flatMap((page) => page.content) ?? [];

  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-3 pt-2">
        <TouchableOpacity
          onPress={() => router.back()}
          accessibilityRole="button"
          accessibilityLabel={t('common.back')}
          className="mr-3 h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
        >
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        <View className="flex-1">
          <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{t('offers.toBook')}</Text>
          <Text className="text-xs" style={{ color: colors.textSecondary }}>
            {t('offers.toBookSubtitle')}
          </Text>
        </View>
      </View>

      <View className="flex-row gap-2 px-4 pb-3">
        {FILTERS.map((filter) => {
          const active = filter.kind === kind;
          return (
            <TouchableOpacity
              key={filter.label}
              onPress={() => setKind(filter.kind)}
              accessibilityRole="button"
              accessibilityState={{ selected: active }}
              className="px-4"
              style={{
                minHeight: 44,
                justifyContent: 'center',
                borderRadius: 12,
                backgroundColor: active ? colors.primary : colors.elevated,
              }}
            >
              <Text
                className="text-sm font-bold"
                style={{ color: active ? '#FFFFFF' : colors.textSecondary }}
              >
                {filter.label}
              </Text>
            </TouchableOpacity>
          );
        })}
      </View>

      {query.isPending ? (
        <ActivityIndicator className="mt-10" color={colors.primary} />
      ) : query.isError ? (
        <ErrorState
          title={t('offers.listUnavailable')}
          message={t('offers.loadFailed')}
          retry={() => void query.refetch()}
        />
      ) : offers.length === 0 ? (
        <EmptyState
          title={t('offers.empty')}
          message={t('offers.emptyBody')}
          icon={<Icon name="calendar-outline" size={60} color={colors.textMuted} />}
        />
      ) : (
        <FlatList
          data={offers}
          keyExtractor={(item) => item.id}
          contentContainerStyle={{ padding: 16, paddingBottom: 40 }}
          refreshing={query.isRefetching}
          onRefresh={() => void query.refetch()}
          onEndReached={() => {
            if (query.hasNextPage && !query.isFetchingNextPage) void query.fetchNextPage();
          }}
          onEndReachedThreshold={0.4}
          ListFooterComponent={query.isFetchingNextPage
            ? <ActivityIndicator className="py-4" color={colors.primary} />
            : undefined}
          renderItem={({ item }) => (
            <OfferCard offer={item} onPress={() => router.push(`/(offers)/${item.id}`)} />
          )}
        />
      )}
    </SafeScreen>
  );
}
