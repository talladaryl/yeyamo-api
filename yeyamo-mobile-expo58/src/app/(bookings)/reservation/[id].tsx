import { useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { ActivityIndicator, Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import QRCode from 'react-native-qrcode-svg';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { Input } from '@/components/ui/Input';
import { ErrorState } from '@/components/ui/ViewStates';
import { getUserMessage } from '@/services/api/errors';
import { useThemeStore } from '@/features/theme/theme.store';
import {
  useBookingQr,
  useCancelOfferBooking,
  useMyBooking,
  usePublicOffer,
} from '@/features/offers/useOffers';
import { conditionsSentence, forecastCancellation } from '@/features/offers/cancellation';
import { formatDoualaDateTime, formatPrice } from '@/features/partner-shared/douala-time';
import {
  CANCELLATION_WINDOW_LABEL,
  type BookingStatus,
  type CancellationOutcome,
} from '@/features/offers/offers.types';

/** Comment chaque état se dit au titulaire de la réservation. */
function getStatusLabel(translate: ReturnType<typeof useTypedT>): Record<BookingStatus, string> {
  return {
  PENDING: translate('events.paymentPendingTitle'),
  CONFIRMED: translate('profile.confirmed2'),
  CHECKED_IN: translate('booking.checkedIn'),
  NO_SHOW: translate('booking.noShow'),
  COMPLETED: translate('booking.ended'),
  CANCELLED: translate('adventure.cancelled'),
  CANCELLED_LATE: translate('booking.lateCancellation'),
};
}

export default function ReservationDetailScreen() {
  const translate = useTypedT();
  const STATUS_LABEL = getStatusLabel(translate);
  const params = useLocalSearchParams<{ id?: string }>();
  const bookingId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const query = useMyBooking(bookingId);
  const booking = query.data;
  // Le titre et le lieu vivent sur l'offre ; la réservation ne porte que ses propres
  // données. Si l'offre n'est plus publiée, l'écran reste utilisable sans elle.
  const offer = usePublicOffer(booking?.offerId ?? '');
  const qr = useBookingQr(booking?.status === 'CONFIRMED' ? bookingId : '');
  const cancel = useCancelOfferBooking(bookingId);

  const [reason, setReason] = useState('');
  const [asking, setAsking] = useState(false);
  const [outcome, setOutcome] = useState<CancellationOutcome | null>(null);
  const [failure, setFailure] = useState<string | null>(null);

  if (query.isPending) {
    return <SafeScreen><ActivityIndicator className="mt-20" color={colors.primary} /></SafeScreen>;
  }
  if (query.isError || !booking) {
    return (
      <SafeScreen>
        <ErrorState
          title={translate('booking.bookingNotFound')}
          message={translate('booking.couldntLoadThisBookingTryAgainShortly')}
          retry={() => void query.refetch()}
        />
      </SafeScreen>
    );
  }

  const table = booking.offerKind === 'TABLE';
  const paid = booking.totalAmount ?? 0;
  const forecast = forecastCancellation(booking);
  /**
   * « Annuler » n'apparaît que si l'annulation a une chance d'aboutir.
   *
   * <p>Hors délai sur une activité, le serveur refusera : proposer le bouton pour
   * répondre « impossible » ferait espérer pour rien. La raison est déjà écrite dans le
   * bloc des conditions.</p>
   */
  const cancellable = booking.offerId !== null
    && forecast.kind !== 'CLOSED'
    && forecast.kind !== 'REFUSED';

  const confirmCancellation = async () => {
    setFailure(null);
    try {
      const result = await cancel.mutateAsync(reason.trim());
      setOutcome(result);
      setAsking(false);
      setReason('');
    } catch (error) {
      setFailure(getUserMessage(error));
    }
  };

  const ask = () => {
    // La question posée vient de la prévision, calculée sur la copie des conditions
    // portée par la réservation. La réponse du serveur, elle, vient après.
    const message = forecast.kind === 'IN_TIME'
      ? translate('booking.refundInTime', { amount: formatPrice(forecast.refundAmount) })
      : forecast.kind === 'LATE_RETAINED'
        ? translate('booking.retainedDeposit', { amount: formatPrice(forecast.amountRetained) })
        : translate('booking.thisBookingIsFreeItWillSimply');

    Alert.alert(translate('booking.cancelThisBooking'), message, [
      { text: translate('booking.keepMyBooking'), style: 'cancel' },
      { text: translate('booking.cancelBooking'), style: 'destructive', onPress: () => setAsking(true) },
    ]);
  };

  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-3 pt-2">
        <TouchableOpacity
          onPress={() => (router.canGoBack() ? router.back() : router.replace('/(profile)/reservations'))}
          accessibilityRole="button"
          accessibilityLabel={translate('common.back')}
          className="mr-3 h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
        >
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        <View className="flex-1">
          <Text className="text-lg font-extrabold" numberOfLines={1} style={{ color: colors.text }}>
            {offer.data?.title ?? translate('booking.myBooking')}
          </Text>
          <Text className="text-xs" style={{ color: colors.textSecondary }}>
            {STATUS_LABEL[booking.status]}
          </Text>
        </View>
      </View>

      <ScrollView contentContainerStyle={{ padding: 16, paddingBottom: 40 }}>
        {/* Le QR, en grand : il est scanné à l'entrée, souvent en plein soleil. */}
        <View className="items-center p-5" style={{ borderRadius: 12, backgroundColor: '#FFFFFF' }}>
          {booking.status !== 'CONFIRMED' ? (
            <>
              <Icon name="qr-code-outline" size={80} color={colors.textMuted} />
              <Text className="mt-3 text-center text-xs" style={{ color: colors.textSecondary }}>
                {booking.status === 'PENDING'
                  ? translate('booking.yourQrCodeWillAppearOncePayment')
                  : translate('booking.noQrCodeForThisBooking')}
              </Text>
            </>
          ) : qr.isPending ? (
            <ActivityIndicator color={colors.text} />
          ) : qr.data?.token ? (
            <>
              <QRCode value={qr.data.token} size={230} backgroundColor="#FFFFFF" color={colors.text} />
              <Text className="mt-4 text-center text-xs font-bold" style={{ color: colors.text }}>
                {booking.reference}
              </Text>
            </>
          ) : (
            <>
              <Icon name="alert-circle-outline" size={54} color="#EF4444" />
              <Text className="mt-3 text-center text-xs" style={{ color: colors.textSecondary }}>
                {translate('booking.couldntLoadTheQrCode')}
              </Text>
              <TouchableOpacity
                onPress={() => void qr.refetch()}
                accessibilityRole="button"
                className="mt-3 px-4"
                style={{ minHeight: 44, justifyContent: 'center', borderRadius: 12, backgroundColor: '#EF4444' }}
              >
                <Text className="font-bold text-white">{translate('common.retry')}</Text>
              </TouchableOpacity>
            </>
          )}
        </View>

        <View
          className="mt-4 p-4"
          style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
        >
          <Line label={translate('offers.reference')} value={booking.reference} />
          <Line
            label={translate('offers.slot')}
            value={booking.slotStartsAt ? formatDoualaDateTime(booking.slotStartsAt) : translate('explore.detail.notProvided')}
          />
          <Line label={table ? translate('offers.covers') : translate('offers.people')} value={String(booking.quantity)} />
          <Line label={table ? translate('booking.depositPaid') : translate('booking.paid')} value={paid > 0 ? formatPrice(paid) : translate('common.free')} />
          {booking.amountRetained > 0 ? (
            <Line label={translate('booking.amountRetained')} value={formatPrice(booking.amountRetained)} />
          ) : null}
          {booking.checkedInAt ? (
            <Line label={translate('booking.checkIn')} value={formatDoualaDateTime(booking.checkedInAt)} />
          ) : null}
        </View>

        {offer.data?.locationName ? (
          <View
            className="mt-3 flex-row items-start p-4"
            style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
          >
            <Icon library="feather" name="map-pin" size={16} color={colors.textSecondary} />
            <View className="ml-2 flex-1">
              <Text className="text-sm font-semibold" style={{ color: colors.text }}>
                {offer.data.locationName}
              </Text>
              {offer.data.locationAddress ? (
                <Text className="text-xs" style={{ color: colors.textSecondary }}>
                  {offer.data.locationAddress}
                </Text>
              ) : null}
            </View>
          </View>
        ) : null}

        {booking.offerId && booking.cancellationWindow ? (
          <View
            className="mt-3 p-4"
            style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
          >
            <Text className="text-sm font-bold" style={{ color: colors.text }}>{translate('offers.cancellationTerms')}</Text>
            <Text className="mt-1.5 text-xs leading-5" style={{ color: colors.textSecondary }}>
              {conditionsSentence({
                kind: booking.offerKind ?? 'ACTIVITY',
                cancellationWindow: booking.cancellationWindow,
                lateToleranceMinutes: booking.lateToleranceMinutes,
                paid: paid > 0,
              })}
            </Text>
            {forecast.kind === 'IN_TIME' ? (
              <Text className="mt-2 text-xs" style={{ color: colors.textMuted }}>
                {translate('booking.freeCancellationUntil')} {formatDoualaDateTime(forecast.deadline)}.
              </Text>
            ) : null}
            {forecast.kind === 'REFUSED' ? (
              <Text className="mt-2 text-xs" style={{ color: colors.textMuted }}>
                {translate('booking.theTimeLimitOf')} {forecast.windowLabel} {translate('booking.hasPassedYouCanNoLongerCancel')}
              </Text>
            ) : null}
          </View>
        ) : null}

        {/* Le texte de confirmation vient de la réponse du serveur, pas de la prévision :
            c'est lui qui a décidé du remboursement et du montant conservé. */}
        {outcome ? (
          <View className="mt-4 p-4" style={{ borderRadius: 12, backgroundColor: colors.accentSoft }}>
            <Text className="text-sm font-bold" style={{ color: colors.text }}>
              {outcome.status === 'CANCELLED_LATE' ? translate('booking.bookingCanceledAfterTheDeadline') : translate('notifications.templates.BOOKING_CANCELLED.title')}
            </Text>
            <Text className="mt-1.5 text-xs leading-5" style={{ color: colors.textSecondary }}>
              {outcome.refundDue
                ? translate('booking.refundRequested', { amount: formatPrice(outcome.refundAmount) })
                : outcome.amountRetained > 0
                  ? translate('booking.retainedAmount', { amount: formatPrice(outcome.amountRetained) })
                  : translate('booking.noPaymentWasRequiredYouWontBe')}
            </Text>
          </View>
        ) : null}

        {failure ? (
          <View className="mt-4 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
            <Text className="text-sm" style={{ color: colors.danger }}>{failure}</Text>
          </View>
        ) : null}

        {asking ? (
          <View
            className="mt-4 p-4"
            style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
          >
            <Text className="text-sm font-bold" style={{ color: colors.text }}>{translate('booking.reasonOptional')}</Text>
            <Input
              value={reason}
              onChangeText={setReason}
              placeholder={translate('booking.whyYouCantMakeIt')}
              multiline
              containerClassName="mt-3"
            />
            <View className="mt-3 flex-row justify-end gap-2">
              <Button label={translate('common.close')} variant="secondary" onPress={() => setAsking(false)} />
              <Button
                label={translate('booking.confirmCancellation')}
                isLoading={cancel.isPending}
                onPress={() => void confirmCancellation()}
              />
            </View>
          </View>
        ) : cancellable && !outcome ? (
          <View className="mt-4">
            <Button label={translate('booking.cancelMyBooking')} variant="outline" onPress={ask} />
            {forecast.kind === 'LATE_RETAINED' ? (
              <Text className="mt-2 text-xs" style={{ color: colors.textMuted }}>
                {translate('booking.theTimeLimitOf')} {booking.cancellationWindow
                  ? CANCELLATION_WINDOW_LABEL[booking.cancellationWindow]
                  : translate('booking.theOffer')} {translate('booking.hasPassedTheVenueWillKeepThe')}
              </Text>
            ) : null}
          </View>
        ) : null}
      </ScrollView>
    </SafeScreen>
  );
}

function Line({ label, value }: { label: string; value: string }) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="flex-row items-start gap-3 py-1">
      <Text className="text-xs" style={{ color: colors.textSecondary }}>{label}</Text>
      <Text className="flex-1 text-right text-xs font-bold" style={{ color: colors.text }}>{value}</Text>
    </View>
  );
}
