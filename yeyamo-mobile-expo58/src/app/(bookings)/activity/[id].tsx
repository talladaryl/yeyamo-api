import { useTypedT } from '@/features/language/useT';
import { useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { Stack, useLocalSearchParams, useRouter } from 'expo-router';

import { MobileMoneyForm, type MobileMoneyPaymentValues } from '@/components/payment/MobileMoneyForm';
import { PAYMENTS_CLOSED_NOTICE } from '@/features/payments/payments';
import ENV from '@/config/env';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import {
  useActivityAvailability,
  useActivityBookingStatus,
  useCreateActivityBooking,
} from '@/features/places/usePlaceActivities';
import type { BackendBooking } from '@/features/places/types';
import { useThemeStore } from '@/features/theme/theme.store';
import { createIdempotencyKey } from '@/services/api/contracts';

function formatDate(value: string) {
  return new Date(value).toLocaleString();
}

const terminalBookingStatuses = ['CONFIRMED', 'CANCELLED', 'COMPLETED'];

export default function ActivityBookingScreen() {
  const translate = useTypedT();
  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const availability = useActivityAvailability(id);
  const booking = useCreateActivityBooking();
  const [selectedSlotId, setSelectedSlotId] = useState<string | null>(null);
  const [quantity, setQuantity] = useState(1);
  const [bookingId, setBookingId] = useState<string | null>(null);
  const [createdBooking, setCreatedBooking] = useState<BackendBooking | null>(null);
  const [shouldPoll, setShouldPoll] = useState(false);
  const [pollingTimedOut, setPollingTimedOut] = useState(false);
  const bookingAttempt = useRef<{ signature: string; key: string } | null>(null);
  const bookingStatus = useActivityBookingStatus(bookingId ?? undefined, shouldPoll);
  const slots = availability.data ?? [];
  const selectedSlot = slots.find((slot) => slot.id === selectedSlotId)
    ?? slots.find((slot) => slot.available > 0)
    ?? null;
  const currentBooking = bookingStatus.data ?? createdBooking;
  const paymentPending = currentBooking?.status === 'PENDING' || currentBooking?.paymentStatus === 'AUTHORIZATION_PENDING';
  const paymentFailed = currentBooking?.status === 'CANCELLED' || currentBooking?.paymentStatus === 'FAILED';
  const bookingConfirmed = currentBooking?.status === 'CONFIRMED'
    || currentBooking?.status === 'COMPLETED'
    || currentBooking?.paymentStatus === 'AUTHORIZED'
    || currentBooking?.paymentStatus === 'NOT_REQUIRED';

  useEffect(() => {
    if (!shouldPoll) return undefined;
    const timer = setTimeout(() => {
      setShouldPoll(false);
      setPollingTimedOut(true);
    }, 2 * 60 * 1000);
    return () => clearTimeout(timer);
  }, [shouldPoll]);

  useEffect(() => {
    if (currentBooking && terminalBookingStatuses.includes(currentBooking.status)) {
      setShouldPoll(false);
    }
  }, [currentBooking]);

  const submit = async (payment?: MobileMoneyPaymentValues) => {
    if (!selectedSlot || selectedSlot.available < quantity) return;
    if (selectedSlot.isPaid && !payment) return;

    const signature = `${selectedSlot.id}:${quantity}:${payment?.operator ?? ''}:${payment?.phoneNumber ?? ''}`;
    if (bookingAttempt.current?.signature !== signature) {
      bookingAttempt.current = { signature, key: createIdempotencyKey() };
    }

    try {
      const result = await booking.mutateAsync({
        slotId: selectedSlot.id,
        quantity,
        ...(payment ?? {}),
        idempotencyKey: bookingAttempt.current.key,
      });
      setCreatedBooking(result);
      if (result.status === 'PENDING' || result.paymentStatus === 'AUTHORIZATION_PENDING') {
        setBookingId(result.id);
        setPollingTimedOut(false);
        setShouldPoll(true);
        return;
      }
      Alert.alert(translate('booking.bookingCreated'), translate('booking.yourRequestReferenceIsV0', { v0: String(result.reference) }), [
        { text: translate('offers.seeMyBookings'), onPress: () => router.replace('/(profile)/reservations') },
      ]);
    } catch {
      Alert.alert(translate('booking.couldntBook'), translate('booking.couldntCreateYourBookingTryAgainShortly'));
    }
  };

  const resetPayment = () => {
    bookingAttempt.current = null;
    setBookingId(null);
    setCreatedBooking(null);
    setShouldPoll(false);
    setPollingTimedOut(false);
  };

  return (
    <SafeScreen>
      <Stack.Screen options={{ title: translate('booking.bookAnActivity') }} />
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ padding: 20, paddingBottom: 40 }}>
        <TouchableOpacity onPress={() => router.back()} className="mb-5 flex-row items-center">
          <Icon name="chevron-back" size={22} color={colors.text} />
          <Text className="ml-1 font-semibold" style={{ color: colors.text }}>{translate('common.back')}</Text>
        </TouchableOpacity>
        <Text className="text-2xl font-extrabold" style={{ color: colors.text }}>{translate('booking.chooseATimeSlot')}</Text>
        <Text className="mt-2 text-sm" style={{ color: colors.textSecondary }}>
          {translate('booking.chooseAnAvailableTimeSlotBeforeConfirming')}
        </Text>

        {availability.isLoading ? <View className="mt-10 items-center"><ActivityIndicator color={colors.primary} /></View> : null}
        {availability.isError ? <Text className="mt-8 text-center" style={{ color: colors.textSecondary }}>{translate('booking.timeSlotsAreUnavailableRightNowTry')}</Text> : null}
        {!availability.isLoading && !availability.isError && slots.length === 0 ? <Text className="mt-8 text-center" style={{ color: colors.textSecondary }}>{translate('booking.noTimeSlotsAreAvailableRightNow')}</Text> : null}
        {slots.length > 0 ? <View className="mt-6 gap-3">
          {slots.map((slot) => {
            const selectable = slot.available > 0;
            const selected = selectedSlot?.id === slot.id;
            return <TouchableOpacity key={slot.id} disabled={!selectable || Boolean(bookingId)} onPress={() => setSelectedSlotId(slot.id)} className="rounded-2xl border p-4" style={{ backgroundColor: selected ? colors.elevated : colors.card, borderColor: selected ? colors.primary : colors.border, opacity: selectable ? 1 : 0.55 }}>
              <Text className="font-bold" style={{ color: colors.text }}>{formatDate(slot.startsAt)}</Text>
              <Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{translate('booking.until')} {formatDate(slot.endsAt)}</Text>
              <Text className="mt-2 text-sm font-semibold" style={{ color: colors.text }}>{slot.available} {translate('booking.spotsAvailable')} {slot.isPaid ? `${slot.amount.toLocaleString()} ${slot.currency ?? ''}` : translate('common.free')}</Text>
            </TouchableOpacity>;
          })}
        </View> : null}

        {selectedSlot ? <View className="mt-7 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
          <Text className="font-bold" style={{ color: colors.text }}>{translate('booking.numberOfParticipants')}</Text>
          <View className="mt-3 flex-row items-center gap-4">
            <TouchableOpacity disabled={Boolean(bookingId)} onPress={() => setQuantity((current) => Math.max(1, current - 1))} className="h-10 w-10 items-center justify-center rounded-full border" style={{ borderColor: colors.border }}><Text style={{ color: colors.text }}>−</Text></TouchableOpacity>
            <Text className="text-lg font-bold" style={{ color: colors.text }}>{quantity}</Text>
            <TouchableOpacity disabled={Boolean(bookingId) || quantity >= selectedSlot.available} onPress={() => setQuantity((current) => Math.min(selectedSlot.available, current + 1))} className="h-10 w-10 items-center justify-center rounded-full border" style={{ borderColor: colors.border, opacity: quantity >= selectedSlot.available ? 0.5 : 1 }}><Text style={{ color: colors.text }}>+</Text></TouchableOpacity>
          </View>

          {/* R2 lot B : le creneau est payant mais les paiements sont fermes. La reservation reste possible, sans acompte ; le serveur refuse de son cote. */}
          {!bookingId && selectedSlot.isPaid && !ENV.PAYMENTS_ENABLED ? <View className="mt-5 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}><Text className="text-sm" style={{ color: colors.text }}>{PAYMENTS_CLOSED_NOTICE.offer}</Text></View> : null}
          {!bookingId && selectedSlot.isPaid && ENV.PAYMENTS_ENABLED ? <View className="mt-5"><MobileMoneyForm amount={selectedSlot.amount * quantity} currency={selectedSlot.currency ?? 'XAF'} submitLabel={translate('offers.payAndBook')} isSubmitting={booking.isPending} onSubmit={submit} /></View> : null}
          {!bookingId && (!selectedSlot.isPaid || !ENV.PAYMENTS_ENABLED) ? <View className="mt-5"><Button label={translate('booking.confirmBooking')} onPress={() => void submit()} isLoading={booking.isPending} /></View> : null}
          {paymentPending && !pollingTimedOut ? <BookingStatus color="#F59E0B" title={translate('events.paymentPendingTitle')} detail={translate('booking.confirmPaymentOnYourPhoneWeCheck')} /> : null}
          {bookingStatus.isError && !pollingTimedOut ? <BookingStatus color={colors.primary} title={translate('tickets.checkStopped')} detail={translate('tickets.checkBody')} /> : null}
          {paymentFailed ? <View><BookingStatus color={colors.primary} title={translate('events.paymentFailed')} detail={translate('booking.noBookingWasConfirmed')} /><View className="mt-3"><Button label={translate('common.retry')} onPress={resetPayment} /></View></View> : null}
          {pollingTimedOut ? <View><BookingStatus color={colors.primary} title={translate('offers.confirmationDelayed')} detail={translate('booking.paymentHasntBeenConfirmedYetCheckThe')} /><View className="mt-3"><Button label={translate('common.retry')} onPress={resetPayment} /></View></View> : null}
          {bookingConfirmed && bookingId ? <View><BookingStatus color="#22C55E" title={translate('offers.bookingConfirmed')} detail={translate('events.confirmationFromBackend')} /><View className="mt-3"><Button label={translate('offers.seeMyBookings')} onPress={() => router.replace('/(profile)/reservations')} /></View></View> : null}
        </View> : null}
      </ScrollView>
    </SafeScreen>
  );
}

function BookingStatus({ color, title, detail }: { color: string; title: string; detail: string }) {
  return <View className="mt-5 rounded-xl border p-4" style={{ borderColor: color }}><Text className="font-bold" style={{ color }}>{title}</Text><Text className="mt-1 text-xs" style={{ color }}>{detail}</Text></View>;
}
