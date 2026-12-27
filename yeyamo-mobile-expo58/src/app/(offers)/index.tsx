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

const FILTERS: { label: string; kind: OfferKind | null }[] = [
  { label: 'Tout', kind: null },
  { label: 'Activités', kind: 'ACTIVITY' },
  { label: 'Tables', kind: 'TABLE' },
];

export default function PublicOffersScreen() {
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
          accessibilityLabel="Retour"
          className="mr-3 h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
        >
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        <View className="flex-1">
          <Text className="text-xl font-extrabold" style={{ color: colors.text }}>À réserver</Text>
          <Text className="text-xs" style={{ color: colors.textSecondary }}>
            Activités et tables, créneau par créneau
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
          title="Offres indisponibles"
          message="Les offres n’ont pas pu être chargées. Réessayez dans un instant."
          retry={() => void query.refetch()}
        />
      ) : offers.length === 0 ? (
        <EmptyState
          title="Aucune offre pour le moment"
          message="Les activités et les tables réservables apparaîtront ici."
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
