import { useTypedT } from '@/features/language/useT';
import { Text, View } from 'react-native';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { mediaContentUrl } from '@/services/api/contracts';
import { useThemeStore } from '@/features/theme/theme.store';
import { formatDoualaDateTime, formatPrice } from '@/features/partner-shared/douala-time';
import { depositAmount } from '@/features/offers/deposit';
import {
  CANCELLATION_WINDOW_LABEL,
  type CancellationWindow,
  type OfferKind,
  type OfferSlot,
} from '@/features/partner-offers/partner-offers.types';

/**
 * L'aperçu de la dernière étape : ce que l'explorateur verra.
 *
 * <p>Rendu depuis la saisie, pas d'une seconde lecture du serveur : le partenaire doit
 * reconnaître son offre avant de la publier, et un aperçu qui attend une requête
 * n'aide pas.</p>
 */
export function OfferPreview({
  kind,
  title,
  description,
  unitPrice,
  depositRate,
  cancellationWindow,
  lateToleranceMinutes,
  placeName,
  placeAddress,
  pendingPlace,
  coverMediaId,
  slots,
}: {
  kind: OfferKind;
  title: string;
  description: string;
  unitPrice: number;
  depositRate: number | null;
  cancellationWindow: CancellationWindow;
  lateToleranceMinutes: number | null;
  placeName: string | null;
  placeAddress: string | null;
  pendingPlace: boolean;
  coverMediaId: string | null;
  slots: readonly OfferSlot[];
}) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const table = kind === 'TABLE';
  const upcoming = slots
    .filter((slot) => slot.open && new Date(slot.startsAt).getTime() > Date.now())
    .slice(0, 4);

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
          <Text className="text-xs font-bold uppercase" style={{ color: colors.textSecondary }}>
            {table ? translate('offers.table') : translate('auth.partnerScreen.activity')}
          </Text>
          <Text className="mt-1 text-lg font-extrabold" style={{ color: colors.text }}>{title || translate('partnerEvents.untitled')}</Text>
          <View className="mt-2 flex-row items-center">
            <Icon library="feather" name="map-pin" size={14} color={colors.textSecondary} />
            <Text className="ml-2 flex-1 text-xs" style={{ color: colors.textSecondary }}>
              {placeName ?? translate('booking.placeToBeConfirmed')}{placeAddress ? ` · ${placeAddress}` : ''}
            </Text>
          </View>
          {pendingPlace ? (
            <Text className="mt-2 text-xs" style={{ color: colors.textMuted }}>
              {translate('partnerOffers.yeyamoIsVerifyingThePlaceYourOffer')}
            </Text>
          ) : null}
          {description ? (
            <Text className="mt-3 text-sm leading-5" style={{ color: colors.text }}>{description}</Text>
          ) : null}
        </View>
      </View>

      {/* L'encadré des conditions : ce que l'acheteur lira avant de réserver. */}
      <View
        className="mt-4 p-4"
        style={{ borderRadius: 12, borderWidth: 1, borderColor: colors.border, backgroundColor: colors.card }}
      >
        <Text className="text-sm font-bold" style={{ color: colors.text }}>{translate('partner.terms')}</Text>
        <Text className="mt-2 text-xs" style={{ color: colors.text }}>
          {unitPrice === 0
            ? translate('partnerOffers.free')
            : table
              ? translate('partnerOffers.depositOfV0OfTheAveragePrice', { v0: String(depositRate), v1: String(formatPrice(unitPrice)) })
              : translate('partnerOffers.v0PerPerson', { v0: String(formatPrice(unitPrice)) })}
        </Text>
        {unitPrice > 0 && table && depositRate != null ? (
          <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
            {translate('partner.for2People')} {formatPrice(depositAmount(unitPrice, 2, depositRate))} {translate('partnerOffers.deposit')}
          </Text>
        ) : null}
        <Text className="mt-2 text-xs" style={{ color: colors.text }}>
          {table
            ? translate('partnerOffers.cancelAtLeastV0InAdvanceFor', { v0: String(CANCELLATION_WINDOW_LABEL[cancellationWindow]) })
            : translate('partnerOffers.freeCancellationUpToV0BeforehandAfter', { v0: String(CANCELLATION_WINDOW_LABEL[cancellationWindow]) })}
        </Text>
        {table && lateToleranceMinutes != null ? (
          <Text className="mt-2 text-xs" style={{ color: colors.text }}>
            {translate('partnerOffers.gracePeriod')} {lateToleranceMinutes} {translate('partnerOffers.minutesAfterThatTheTableMayBe')}
          </Text>
        ) : null}
      </View>

      <Text className="mb-2 mt-5 text-sm font-semibold" style={{ color: colors.text }}>
        {translate('partner.upcomingTimeSlots')}
      </Text>
      {upcoming.length === 0 ? (
        <Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('partnerOffers.noUpcomingTimeSlots')}</Text>
      ) : null}
      {upcoming.map((slot) => (
        <View
          key={slot.id}
          className="mb-2 flex-row items-center p-3.5"
          style={{ borderRadius: 12, borderWidth: 1, borderColor: colors.border, backgroundColor: colors.card }}
        >
          <Icon library="feather" name="clock" size={15} color={colors.textSecondary} />
          <Text className="ml-3 flex-1 text-sm" style={{ color: colors.text }}>
            {formatDoualaDateTime(slot.startsAt)}
          </Text>
          <Text className="text-xs" style={{ color: colors.textSecondary }}>
            {slot.available} {table ? translate('partner.guests') : translate('partner.spots')}
          </Text>
        </View>
      ))}
    </View>
  );
}
