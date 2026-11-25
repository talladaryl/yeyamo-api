import { Text, TouchableOpacity, View } from 'react-native';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { mediaContentUrl } from '@/services/api/contracts';
import { useThemeStore } from '@/features/theme/theme.store';
import { formatDoualaDateTime, formatPrice } from '@/features/partner-shared/douala-time';
import type { PartnerOfferSummary } from '@/features/partner-offers/partner-offers.types';

/** Comment chaque état se dit au partenaire. */
const STATUS_LABEL: Record<PartnerOfferSummary['status'], string> = {
  DRAFT: 'Brouillon',
  PUBLISHED: 'Publiée',
  ARCHIVED: 'Archivée',
};

export function PartnerOfferCard({
  offer,
  onPress,
}: {
  offer: PartnerOfferSummary;
  onPress: () => void;
}) {
  const colors = useThemeStore((state) => state.colors);
  const table = offer.kind === 'TABLE';
  const published = offer.status === 'PUBLISHED';

  return (
    <TouchableOpacity
      onPress={onPress}
      accessibilityRole="button"
      accessibilityLabel={`${offer.title}, ${table ? 'table' : 'activité'}, ${STATUS_LABEL[offer.status]}`}
      className="mb-4 overflow-hidden"
      style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
    >
      <View style={{ aspectRatio: 16 / 9, backgroundColor: colors.elevated }}>
        {offer.coverMediaId ? (
          <Image
            source={{ uri: mediaContentUrl(offer.coverMediaId) }}
            style={{ width: '100%', height: '100%' }}
            contentFit="cover"
            transition={150}
          />
        ) : (
          <View className="flex-1 items-center justify-center">
            <Icon library="feather" name="image" size={26} color={colors.textMuted} />
          </View>
        )}
        {/* La pastille du type : « Activité » ou « Table », parce que les deux ne se
            réservent pas de la même façon. */}
        <View className="absolute left-3 top-3 px-2.5 py-1" style={{ borderRadius: 12, backgroundColor: colors.surfaceGlassStrong }}>
          <Text className="text-[11px] font-bold" style={{ color: colors.text }}>
            {table ? 'Table' : 'Activité'}
          </Text>
        </View>
        <View
          className="absolute right-3 top-3 px-2.5 py-1"
          style={{ borderRadius: 12, backgroundColor: published ? '#DCFCE7' : colors.surfaceGlassStrong }}
        >
          <Text className="text-[11px] font-bold" style={{ color: published ? '#15803D' : colors.text }}>
            {STATUS_LABEL[offer.status]}
          </Text>
        </View>
      </View>

      <View className="p-3.5">
        <Text className="text-base font-bold" numberOfLines={2} style={{ color: colors.text }}>{offer.title}</Text>
        <View className="mt-2 flex-row items-center">
          <Icon library="feather" name="map-pin" size={13} color={colors.textSecondary} />
          <Text className="ml-2 flex-1 text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>
            {offer.locationName ?? 'Lieu à confirmer'}
          </Text>
        </View>
        <View className="mt-1 flex-row items-center">
          <Icon library="feather" name="clock" size={13} color={colors.textSecondary} />
          <Text className="ml-2 text-xs" style={{ color: colors.textSecondary }}>
            {offer.nextSlotStartsAt
              ? `Prochain créneau : ${formatDoualaDateTime(offer.nextSlotStartsAt)}`
              : 'Aucun créneau à venir'}
          </Text>
        </View>
        <View className="mt-2 flex-row items-center justify-between">
          <Text className="text-sm font-bold" style={{ color: colors.primary }}>
            {formatPrice(offer.unitPrice)}
            <Text className="text-xs font-normal" style={{ color: colors.textSecondary }}>
              {offer.unitPrice > 0 ? (table ? ' / couvert' : ' / personne') : ''}
            </Text>
          </Text>
          {/* `null` : la billetterie des réservations n'a pas répondu. Mieux vaut ne
              rien annoncer qu'un zéro qui ferait croire à une absence de réservation. */}
          {offer.upcomingBookings !== null ? (
            <Text className="text-xs font-semibold" style={{ color: colors.text }}>
              {offer.upcomingBookings} réservation{offer.upcomingBookings === 1 ? '' : 's'} à venir
            </Text>
          ) : null}
        </View>
      </View>
    </TouchableOpacity>
  );
}
