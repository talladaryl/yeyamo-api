import { Text, TouchableOpacity, View } from 'react-native';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { mediaContentUrl } from '@/services/api/contracts';
import { useThemeStore } from '@/features/theme/theme.store';
import { formatDoualaDateTime, formatPrice } from '@/features/partner-shared/douala-time';
import type { PublicOffer } from '@/features/offers/offers.types';

/**
 * La carte d'une offre reservable, partagee par « A reserver » et « Experiences ».
 *
 * <p><strong>AP 2.7 a.</strong> Elle vivait en bas de `(offers)/index.tsx`, non
 * exportee. L'ecran « Experiences », lui, interrogeait l'index de decouverte avec
 * le type {@code EXPERIENCE} -- un type qu'aucun consommateur n'indexe : il
 * n'etait donc jamais rien d'autre que vide. Il liste maintenant les offres de
 * type {@code ACTIVITY}, qui sont exactement ce que « Activites guidees et
 * ateliers » promet, et les deux ecrans dessinent la MEME carte plutot que deux
 * variantes qui divergeront.</p>
 */
export function OfferCard({ offer, onPress }: { offer: PublicOffer; onPress: () => void }) {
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
