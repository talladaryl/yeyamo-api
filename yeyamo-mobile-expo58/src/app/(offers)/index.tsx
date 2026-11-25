import { useState } from 'react';
import { ActivityIndicator, FlatList, Text, TouchableOpacity, View } from 'react-native';
import { Image } from 'expo-image';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { EmptyState, ErrorState } from '@/components/ui/ViewStates';
import { mediaContentUrl } from '@/services/api/contracts';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePublicOffers } from '@/features/offers/useOffers';
import { formatDoualaDateTime, formatPrice } from '@/features/partner-shared/douala-time';
import type { OfferKind, PublicOffer } from '@/features/offers/offers.types';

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

function OfferCard({ offer, onPress }: { offer: PublicOffer; onPress: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  const table = offer.kind === 'TABLE';
  const next = offer.slots.find((slot) => slot.open && slot.available > 0);
  const free = offer.unitPrice <= 0;

  return (
    <TouchableOpacity
      onPress={onPress}
      accessibilityRole="button"
      accessibilityLabel={`${offer.title}, ${table ? 'table' : 'activité'}`}
      className="mb-4 overflow-hidden"
      style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
    >
      <View style={{ aspectRatio: 16 / 9, backgroundColor: colors.elevated }}>
        {offer.coverMediaId ? (
          <Image
            source={{ uri: mediaContentUrl(offer.coverMediaId) }}
            style={{ width: '100%', height: '100%' }}
            contentFit="cover"
          />
        ) : (
          <View className="flex-1 items-center justify-center">
            <Icon library="feather" name="image" size={26} color={colors.textMuted} />
          </View>
        )}
      </View>
      <View className="p-4">
        <Text className="text-xs font-bold uppercase" style={{ color: colors.primary }}>
          {table ? 'Table' : 'Activité'}
        </Text>
        <Text className="mt-1 text-base font-extrabold" numberOfLines={2} style={{ color: colors.text }}>
          {offer.title}
        </Text>
        {offer.locationName ? (
          <Text className="mt-1 text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>
            {offer.locationName}
          </Text>
        ) : null}
        <Text className="mt-2 text-sm font-bold" style={{ color: colors.text }}>
          {free
            ? 'Gratuit'
            : table
              ? `${formatPrice(offer.unitPrice)} par couvert en moyenne`
              : `${formatPrice(offer.unitPrice)} par personne`}
        </Text>
        <Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>
          {next ? `Prochain créneau : ${formatDoualaDateTime(next.startsAt)}` : 'Aucun créneau ouvert'}
        </Text>
      </View>
    </TouchableOpacity>
  );
}
