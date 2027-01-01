import { useTypedT } from '@/features/language/useT';
import { Text, View } from 'react-native';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { mediaContentUrl } from '@/services/api/contracts';
import { useThemeStore } from '@/features/theme/theme.store';
import { formatDoualaDateTime, formatDoualaTime, formatPrice } from '@/features/partner-shared/douala-time';
import type { TicketTypeView } from '@/features/partner-events/partner-events.types';

/**
 * L'aperçu de l'étape 5 : ce que l'explorateur verra.
 *
 * <p>Il est rendu à partir de la saisie, pas d'une seconde lecture du serveur : le
 * partenaire doit reconnaître son événement avant de le publier, et un aperçu qui
 * attend une requête n'aide pas.</p>
 */
export function EventPreview({
  title,
  description,
  startAt,
  endAt,
  placeName,
  placeAddress,
  pendingPlace,
  coverMediaId,
  ticketTypes,
}: {
  title: string;
  description: string;
  startAt: string | null;
  endAt: string | null;
  placeName: string | null;
  placeAddress: string | null;
  pendingPlace: boolean;
  coverMediaId: string | null;
  ticketTypes: readonly TicketTypeView[];
}) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return (
    <View>
      <View
        className="overflow-hidden"
        style={{ borderRadius: 12, borderWidth: 1, borderColor: colors.border, backgroundColor: colors.card }}
      >
        <View style={{ aspectRatio: 16 / 9, backgroundColor: colors.elevated }}>
          {coverMediaId ? (
            <Image source={{ uri: mediaContentUrl(coverMediaId) }} style={{ width: '100%', height: '100%' }} contentFit="cover" />
          ) : (
            <View className="flex-1 items-center justify-center">
              <Icon library="feather" name="image" size={26} color={colors.textMuted} />
            </View>
          )}
        </View>
        <View className="p-4">
          <Text className="text-lg font-extrabold" style={{ color: colors.text }}>{title || translate('partnerEvents.untitled')}</Text>
          <View className="mt-2 flex-row items-center">
            <Icon library="feather" name="calendar" size={14} color={colors.textSecondary} />
            <Text className="ml-2 text-xs" style={{ color: colors.textSecondary }}>
              {formatDoualaDateTime(startAt)}
              {endAt ? ` → ${formatDoualaTime(endAt)}` : ''}
            </Text>
          </View>
          <View className="mt-1 flex-row items-center">
            <Icon library="feather" name="map-pin" size={14} color={colors.textSecondary} />
            <Text className="ml-2 flex-1 text-xs" style={{ color: colors.textSecondary }}>
              {placeName ?? translate('booking.placeToBeConfirmed')}{placeAddress ? ` · ${placeAddress}` : ''}
            </Text>
          </View>
          {pendingPlace ? (
            <Text className="mt-2 text-xs" style={{ color: colors.textMuted }}>
              {translate('partnerEvents.yeyamoIsVerifyingThePlaceYourEvent')}
            </Text>
          ) : null}
          {description ? (
            <Text className="mt-3 text-sm leading-5" style={{ color: colors.text }}>{description}</Text>
          ) : null}
        </View>
      </View>

      <Text className="mb-2 mt-5 text-sm font-semibold" style={{ color: colors.text }}>{translate('events.tickets')}</Text>
      {ticketTypes.length === 0 ? (
        <Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('partnerEvents.noTicketTypes')}</Text>
      ) : null}
      {ticketTypes.map((type) => (
        <View
          key={type.id}
          className="mb-2 flex-row items-center p-3.5"
          style={{ borderRadius: 12, borderWidth: 1, borderColor: colors.border, backgroundColor: colors.card }}
        >
          <View className="flex-1">
            <Text className="text-sm font-bold" style={{ color: colors.text }}>{type.name}</Text>
            {type.description ? (
              <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>{type.description}</Text>
            ) : null}
          </View>
          <Text className="text-sm font-extrabold" style={{ color: colors.primary }}>{formatPrice(type.price)}</Text>
        </View>
      ))}
    </View>
  );
}
