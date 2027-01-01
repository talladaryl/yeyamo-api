import { useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { ActivityIndicator, Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePartnerOffer } from '@/features/partner-offers/usePartnerOffers';
import { useOfferSlots } from '@/features/partner-offers/useSlots';
import { useMarkAttendance, useSlotParticipants } from '@/features/partner-offers/useParticipants';
import { formatDoualaDateTime, formatPrice } from '@/features/partner-shared/douala-time';
import { getUserMessage } from '@/services/api/errors';
import type { BookingStatus, SlotParticipant } from '@/features/partner-offers/partner-offers.types';

/** Comment chaque état d'une réservation se dit au partenaire. */
function getStatusLabel(translate: ReturnType<typeof useTypedT>): Record<BookingStatus, string> {
  return {
  PENDING: translate('events.paymentPendingTitle'),
  CONFIRMED: translate('profile.confirmed2'),
  CHECKED_IN: translate('partner.present'),
  NO_SHOW: translate('partner.absentFromEvent'),
  COMPLETED: translate('booking.ended'),
  CANCELLED: translate('adventure.cancelled'),
  CANCELLED_LATE: translate('partner.canceledLate'),
};
}

export default function SlotParticipantsScreen() {
  const translate = useTypedT();
  const STATUS_LABEL = getStatusLabel(translate);
  const params = useLocalSearchParams<{ id?: string; slotId?: string }>();
  const offerId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const slotId = Array.isArray(params.slotId) ? params.slotId[0] ?? '' : params.slotId ?? '';
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const offer = usePartnerOffer(offerId);
  const slots = useOfferSlots(offerId);
  const participants = useSlotParticipants(slotId);
  const mark = useMarkAttendance(slotId);
  const [failure, setFailure] = useState<string | null>(null);

  const slot = (slots.data ?? []).find((item) => item.id === slotId);
  const table = offer.data?.kind === 'TABLE';

  const present = async (participant: SlotParticipant) => {
    setFailure(null);
    try {
      await mark.mutateAsync({ bookingId: participant.bookingId, status: 'PRESENT' });
    } catch (error) {
      setFailure(getUserMessage(error));
    }
  };

  const absent = (participant: SlotParticipant) => {
    Alert.alert(
      translate('partner.markAsANoShow'),
      participant.amountPaid > 0
        ? translate('partner.theDepositOfV0WillBeRetained', { v0: String(formatPrice(participant.amountPaid)) })
        : translate('partner.noPaymentWasMadeForThisBooking'),
      [
        { text: translate('common.cancel'), style: 'cancel' },
        {
          text: translate('partner.markAsANoShow2'),
          style: 'destructive',
          onPress: async () => {
            setFailure(null);
            try {
              await mark.mutateAsync({ bookingId: participant.bookingId, status: 'NO_SHOW' });
            } catch (error) {
              setFailure(getUserMessage(error));
            }
          },
        },
      ],
    );
  };

  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-3 pt-2">
        <TouchableOpacity
          onPress={() => router.back()}
          accessibilityRole="button"
          accessibilityLabel={translate('common.back')}
          className="mr-3 h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
        >
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        <View className="flex-1">
          <Text className="text-lg font-extrabold" style={{ color: colors.text }}>{translate('events.participants')}</Text>
          <Text className="text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>
            {slot ? formatDoualaDateTime(slot.startsAt) : (offer.data?.title ?? translate('offers.slot'))}
          </Text>
        </View>
      </View>

      <View className="px-4 pb-3">
        <Button
          label={translate('profile.scan')}
          onPress={() => router.push(
            `/(partner-dashboard)/event/${offerId}/ticket-scans?slotId=${slotId}&title=${encodeURIComponent(offer.data?.title ?? translate('offers.offer'))}`)}
        />
      </View>

      <ScrollView contentContainerStyle={{ padding: 16, paddingBottom: 40 }}>
        {participants.isPending ? <ActivityIndicator color={colors.primary} /> : null}
        {!participants.isPending && (participants.data?.length ?? 0) === 0 ? (
          <Text className="text-sm" style={{ color: colors.textSecondary }}>
            {translate('partner.noBookingsForThisSlot')}
          </Text>
        ) : null}

        {(participants.data ?? []).map((participant) => (
          <View
            key={participant.bookingId}
            className="mb-3 p-4"
            style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
          >
            <View className="flex-row items-start">
              <View className="h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.accentSoft }}>
                <Icon library="feather" name="user" size={17} color={colors.primary} />
              </View>
              <View className="ml-3 flex-1">
                <Text className="text-sm font-bold" style={{ color: colors.text }}>{participant.displayName}</Text>
                <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>
                  {participant.partySize} {table ? translate('partner.guest') : translate('partner.person')}{participant.partySize === 1 ? '' : 's'}
                  {participant.amountPaid > 0 ? translate('partner.v0Paid', { v0: String(formatPrice(participant.amountPaid)) }) : ' ' + translate('partner.free')}
                </Text>
                <Text className="mt-0.5 text-xs" style={{ color: colors.textMuted }}>
                  {translate('partner.ref')} {participant.reference}
                </Text>
              </View>
              <Text
                className="text-[11px] font-bold"
                style={{
                  color: participant.status === 'CHECKED_IN' ? '#15803D'
                    : participant.status === 'NO_SHOW' ? colors.danger : colors.textSecondary,
                }}
              >
                {STATUS_LABEL[participant.status]}
              </Text>
            </View>

            {participant.amountRetained > 0 ? (
              <Text className="mt-2 text-xs" style={{ color: colors.textSecondary }}>
                {translate('partner.depositRetained')} {formatPrice(participant.amountRetained)}
              </Text>
            ) : null}

            {participant.status === 'CONFIRMED' ? (
              <View className="mt-3 flex-row items-center gap-4">
                <TouchableOpacity
                  onPress={() => void present(participant)}
                  disabled={mark.isPending}
                  accessibilityRole="button"
                  style={{ minHeight: 44, justifyContent: 'center' }}
                >
                  <Text className="text-sm font-bold" style={{ color: colors.primary }}>{translate('partner.present')}</Text>
                </TouchableOpacity>
                {/* « Absent » n'apparaît que si le serveur dit que la tolérance est
                    écoulée : l'écran ne recalcule pas le retard. */}
                {participant.noShowAllowed ? (
                  <TouchableOpacity
                    onPress={() => absent(participant)}
                    disabled={mark.isPending}
                    accessibilityRole="button"
                    style={{ minHeight: 44, justifyContent: 'center' }}
                  >
                    <Text className="text-sm font-bold" style={{ color: colors.danger }}>{translate('partner.absentFromEvent')}</Text>
                  </TouchableOpacity>
                ) : (
                  <Text className="flex-1 text-xs" style={{ color: colors.textMuted }}>
                    {translate('partner.youCanMarkANoShowAfter')}
                  </Text>
                )}
              </View>
            ) : null}
          </View>
        ))}

        {failure ? (
          <View className="mt-2 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
            <Text className="text-sm" style={{ color: colors.danger }}>{failure}</Text>
          </View>
        ) : null}
      </ScrollView>
    </SafeScreen>
  );
}
