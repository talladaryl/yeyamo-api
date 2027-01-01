import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useQuery } from '@tanstack/react-query';
import { Stack, useLocalSearchParams, useRouter } from 'expo-router';
import { Image } from 'expo-image';
import { MobileMoneyForm, type MobileMoneyPaymentValues } from '@/components/payment/MobileMoneyForm';
import { PAYMENTS_CLOSED_NOTICE } from '@/features/payments/payments';
import ENV from '@/config/env';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { experiencesApi } from '@/features/experiences/experiences.api';
import { useActivityAvailability, useActivityBookingStatus, useCreateActivityBooking } from '@/features/places/usePlaceActivities';
import type { BackendBooking } from '@/features/places/types';
import { useThemeStore } from '@/features/theme/theme.store';
import { createIdempotencyKey } from '@/services/api/contracts';

const terminalStatuses = ['CONFIRMED', 'CANCELLED', 'COMPLETED'];
const formatDate = (value: string) => localized.formatDateTime(new Date(value));

export default function ExperienceBooking() {
  const translate = useTypedT();
  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const experience = useQuery({ queryKey: ['experience', id], queryFn: () => experiencesApi.detail(id!), enabled: Boolean(id) });
  const availability = useActivityAvailability(id);
  const booking = useCreateActivityBooking();
  const [selectedSlotId, setSelectedSlotId] = useState<string | null>(null);
  const [quantity, setQuantity] = useState(1);
  const [bookingId, setBookingId] = useState<string | null>(null);
  const [createdBooking, setCreatedBooking] = useState<BackendBooking | null>(null);
  const [shouldPoll, setShouldPoll] = useState(false);
  const [pollingTimedOut, setPollingTimedOut] = useState(false);
  const bookingAttempt = useRef<{ signature: string; key: string } | null>(null);
  const status = useActivityBookingStatus(bookingId ?? undefined, shouldPoll);
  const slots = (availability.data ?? []).filter((slot) => slot.activityType === 'EXPERIENCE');
  const selectedSlot = slots.find((slot) => slot.id === selectedSlotId) ?? slots.find((slot) => slot.available > 0) ?? null;
  const current = status.data ?? createdBooking;
  const pending = current?.status === 'PENDING' || current?.paymentStatus === 'AUTHORIZATION_PENDING';
  const failed = current?.status === 'CANCELLED' || current?.paymentStatus === 'FAILED';
  const confirmed = current?.status === 'CONFIRMED' || current?.status === 'COMPLETED' || current?.paymentStatus === 'AUTHORIZED' || current?.paymentStatus === 'NOT_REQUIRED';

  useEffect(() => {
    if (!shouldPoll) return undefined;
    const timeout = setTimeout(() => { setShouldPoll(false); setPollingTimedOut(true); }, 2 * 60 * 1000);
    return () => clearTimeout(timeout);
  }, [shouldPoll]);
  useEffect(() => { if (current && terminalStatuses.includes(current.status)) setShouldPoll(false); }, [current]);
  useEffect(() => { if (selectedSlot && quantity > selectedSlot.available) setQuantity(Math.max(1, selectedSlot.available)); }, [quantity, selectedSlot]);

  const submit = async (payment?: MobileMoneyPaymentValues) => {
    if (!selectedSlot || selectedSlot.available < quantity || (selectedSlot.isPaid && !payment)) return;
    const signature = `${selectedSlot.id}:${quantity}:${payment?.operator ?? ''}:${payment?.phoneNumber ?? ''}`;
    if (bookingAttempt.current?.signature !== signature) {
      bookingAttempt.current = { signature, key: createIdempotencyKey() };
    }
    try {
      const result = await booking.mutateAsync({ slotId: selectedSlot.id, quantity, ...(payment ?? {}), idempotencyKey: bookingAttempt.current.key });
      setCreatedBooking(result);
      if (result.status === 'PENDING' || result.paymentStatus === 'AUTHORIZATION_PENDING') {
        setBookingId(result.id); setPollingTimedOut(false); setShouldPoll(true); return;
      }
      Alert.alert(translate('booking.bookingCreated'), translate('booking.yourReferenceIsV0', { v0: String(result.reference) }), [{ text: translate('offers.seeMyBookings'), onPress: () => router.replace('/(profile)/reservations') }]);
    } catch (error) {
      Alert.alert(translate('booking.couldntBook'), error instanceof Error ? error.message : translate('booking.tryAgainShortly'));
    }
  };
  const resetPayment = () => { bookingAttempt.current = null; setBookingId(null); setCreatedBooking(null); setShouldPoll(false); setPollingTimedOut(false); };

  if (experience.isLoading || availability.isLoading) return <SafeScreen><View className="flex-1 items-center justify-center"><ActivityIndicator color={colors.primary} /></View></SafeScreen>;
  if (experience.isError || !experience.data) return <SafeScreen><View className="flex-1 items-center justify-center px-8"><Text className="text-center" style={{ color: colors.textSecondary }}>{translate('booking.thisExperienceIsCurrentlyUnavailable')}</Text><Button label={translate('common.back')} onPress={() => router.back()} /></View></SafeScreen>;
  const media = experiencesApi.mediaUrls(experience.data.mediaIds)[0];
  return <SafeScreen><Stack.Screen options={{ title: translate('booking.bookAnExperience') }} /><ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ paddingBottom: 40 }}>
    <View className="flex-row items-center px-4 py-3"><TouchableOpacity onPress={() => router.back()} className="h-11 w-11 items-center justify-center"><Icon name="chevron-back" size={24} color={colors.text} /></TouchableOpacity><Text className="ml-2 text-xl font-extrabold" style={{ color: colors.text }}>{translate('events.book')}</Text></View>
    {media ? <Image source={{ uri: media }} style={{ height: 210, width: '100%' }} contentFit="cover" /> : null}
    <View className="px-5 pt-5"><Text className="text-2xl font-extrabold" style={{ color: colors.text }}>{experience.data.name}</Text><Text className="mt-1" style={{ color: colors.textSecondary }}>{experience.data.address ?? experience.data.city ?? translate('booking.placeToBeConfirmed')}</Text>
      {availability.isError ? <Text className="mt-8 text-center" style={{ color: colors.textSecondary }}>{translate('booking.timeSlotsAreUnavailableRightNowTry')}</Text> : null}
      {!availability.isError && slots.length === 0 ? <Text className="mt-8 text-center" style={{ color: colors.textSecondary }}>{translate('booking.noTimeSlotsAreAvailableForThis')}</Text> : null}
      {slots.length ? <View className="mt-6 gap-3">{slots.map((slot) => { const select = selectedSlot?.id === slot.id; const possible = slot.available > 0; return <TouchableOpacity key={slot.id} disabled={!possible || Boolean(bookingId)} onPress={() => setSelectedSlotId(slot.id)} className="rounded-2xl border p-4" style={{ backgroundColor: select ? colors.elevated : colors.card, borderColor: select ? colors.primary : colors.border, opacity: possible ? 1 : .55 }}><Text className="font-bold" style={{ color: colors.text }}>{formatDate(slot.startsAt)}</Text><Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{translate('booking.until')} {formatDate(slot.endsAt)}</Text><Text className="mt-2 text-sm font-semibold" style={{ color: colors.text }}>{slot.available} {translate('booking.spotsAvailable')} {slot.isPaid ? `${localized.formatNumber(slot.amount)} ${slot.currency ?? ''}` : translate('common.free')}</Text></TouchableOpacity>; })}</View> : null}
      {selectedSlot ? <View className="mt-7 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}><Text className="font-bold" style={{ color: colors.text }}>{translate('booking.numberOfParticipants')}</Text><View className="mt-3 flex-row items-center gap-4"><TouchableOpacity disabled={Boolean(bookingId)} onPress={() => setQuantity((value) => Math.max(1, value - 1))} className="h-10 w-10 items-center justify-center rounded-full border" style={{ borderColor: colors.border }}><Text style={{ color: colors.text }}>−</Text></TouchableOpacity><Text className="text-lg font-bold" style={{ color: colors.text }}>{quantity}</Text><TouchableOpacity disabled={Boolean(bookingId) || quantity >= selectedSlot.available} onPress={() => setQuantity((value) => Math.min(selectedSlot.available, value + 1))} className="h-10 w-10 items-center justify-center rounded-full border" style={{ borderColor: colors.border }}><Text style={{ color: colors.text }}>+</Text></TouchableOpacity></View>
        {/* R2 lot B : le creneau est payant mais les paiements sont fermes. La reservation reste possible, sans acompte ; le serveur refuse de son cote. */}
        {!bookingId && selectedSlot.isPaid && !ENV.PAYMENTS_ENABLED ? <View className="mt-5 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}><Text className="text-sm" style={{ color: colors.text }}>{PAYMENTS_CLOSED_NOTICE.offer}</Text></View> : null}
        {!bookingId && selectedSlot.isPaid && ENV.PAYMENTS_ENABLED ? <View className="mt-5"><MobileMoneyForm amount={selectedSlot.amount * quantity} currency={selectedSlot.currency ?? 'XAF'} submitLabel={translate('offers.payAndBook')} isSubmitting={booking.isPending} onSubmit={submit} /></View> : null}
        {!bookingId && (!selectedSlot.isPaid || !ENV.PAYMENTS_ENABLED) ? <View className="mt-5"><Button label={translate('booking.confirmBooking')} onPress={() => void submit()} isLoading={booking.isPending} /></View> : null}
        {pending && !pollingTimedOut ? <Status color="#F59E0B" title={translate('events.paymentPendingTitle')} detail={translate('booking.confirmPaymentOnYourPhoneWellVerify')} /> : null}
        {status.isError && !pollingTimedOut ? <Status color={colors.primary} title={translate('tickets.checkStopped')} detail={translate('booking.weCantVerifyYourPaymentRightNow')} /> : null}
        {failed ? <View><Status color={colors.primary} title={translate('events.paymentFailed')} detail={translate('booking.noBookingWasConfirmed')} /><View className="mt-3"><Button label={translate('common.retry')} onPress={resetPayment} /></View></View> : null}
        {pollingTimedOut ? <View><Status color={colors.primary} title={translate('offers.confirmationDelayed')} detail={translate('booking.checkTheTransactionAndYourBookingsBefore')} /><View className="mt-3"><Button label={translate('common.retry')} onPress={resetPayment} /></View></View> : null}
        {confirmed && bookingId ? <View><Status color="#22C55E" title={translate('offers.bookingConfirmed')} detail={translate('events.confirmationFromBackend')} /><View className="mt-3"><Button label={translate('offers.seeMyBookings')} onPress={() => router.replace('/(profile)/reservations')} /></View></View> : null}
      </View> : null}
    </View>
  </ScrollView></SafeScreen>;
}

function Status({ color, title, detail }: { color: string; title: string; detail: string }) { return <View className="mt-5 rounded-xl border p-4" style={{ borderColor: color }}><Text className="font-bold" style={{ color }}>{title}</Text><Text className="mt-1 text-xs" style={{ color }}>{detail}</Text></View>; }
