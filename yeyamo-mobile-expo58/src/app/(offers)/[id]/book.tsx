import { useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Modal, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { MobileMoneyForm, type MobileMoneyPaymentValues } from '@/components/payment/MobileMoneyForm';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { ErrorState } from '@/components/ui/ViewStates';
import { createIdempotencyKey } from '@/services/api/contracts';
import { getUserMessage } from '@/services/api/errors';
import { useThemeStore } from '@/features/theme/theme.store';
import { useBookingStatus, useBookOffer, usePublicOffer } from '@/features/offers/useOffers';
import { amountDue } from '@/features/offers/deposit';
import { buyerAmountDue, paymentsClosedNotice } from '@/features/payments/payments';
import ENV from '@/config/env';
import { conditionsSentence } from '@/features/offers/cancellation';
import { formatDateTime, formatTime, formatPrice } from '@/features/language/format';
import type { MyBooking } from '@/features/offers/offers.types';
import { useTypedT as useT, useAppLanguage } from '@/features/language/useT';

/** Les états depuis lesquels le paiement ne bougera plus. */
const SETTLED = ['CONFIRMED', 'CANCELLED', 'COMPLETED', 'CHECKED_IN', 'NO_SHOW', 'CANCELLED_LATE'];

/** Au-delà, l'écran cesse d'interroger et propose de vérifier plus tard. */
const POLL_LIMIT_MS = 2 * 60 * 1000;

export default function BookOfferScreen() {
  const t = useT();
  const language = useAppLanguage();
  const params = useLocalSearchParams<{ id?: string; slotId?: string; partySize?: string }>();
  const offerId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const slotId = Array.isArray(params.slotId) ? params.slotId[0] ?? '' : params.slotId ?? '';
  const partySize = Math.max(1, Number(params.partySize ?? 1) || 1);
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const query = usePublicOffer(offerId);
  const offer = query.data;
  const book = useBookOffer(offerId);

  const [accepted, setAccepted] = useState(false);
  const [bookingId, setBookingId] = useState('');
  const [created, setCreated] = useState<MyBooking | null>(null);
  const [shouldPoll, setShouldPoll] = useState(false);
  const [timedOut, setTimedOut] = useState(false);
  const [failure, setFailure] = useState<{ cause: unknown } | null>(null);
  /**
   * La clé d'idempotence de la tentative en cours.
   *
   * <p>Elle est **réutilisée** tant que l'opérateur et le numéro ne changent pas : une
   * reprise après erreur réseau ne doit pas créer une seconde réservation ni un second
   * paiement.</p>
   */
  const attempt = useRef<{ signature: string; key: string } | null>(null);

  const statusQuery = useBookingStatus(bookingId, shouldPoll);
  const booking = statusQuery.data ?? created;

  useEffect(() => {
    if (!shouldPoll) return undefined;
    const timer = setTimeout(() => { setShouldPoll(false); setTimedOut(true); }, POLL_LIMIT_MS);
    return () => clearTimeout(timer);
  }, [shouldPoll]);

  useEffect(() => {
    if (booking && SETTLED.includes(booking.status)) setShouldPoll(false);
  }, [booking]);

  if (query.isPending) {
    return <SafeScreen><ActivityIndicator className="mt-20" color={colors.primary} /></SafeScreen>;
  }
  if (query.isError || !offer) {
    return (
      <SafeScreen>
        <ErrorState
          title={t('offers.unavailable')}
          message={t('offers.oneLoadFailed')}
          retry={() => void query.refetch()}
        />
      </SafeScreen>
    );
  }

  const slot = offer.slots.find((item) => item.id === slotId) ?? null;
  const table = offer.kind === 'TABLE';
  // R2 lot B : paiements fermes en V1. `buyerAmountDue` ramene le montant a 0, donc
  // `free` devient vrai et c'est le parcours sans acompte qui s'affiche -- celui qui
  // existait deja pour une offre gratuite. Aucun ecran n'est retire, aucune branche
  // nouvelle n'est inventee. Le serveur refuse de son cote (409 PAYMENTS_DISABLED) :
  // les deux barrieres sont independantes.
  const due = buyerAmountDue(
    amountDue(offer.kind, offer.unitPrice, partySize, offer.depositRate),
    ENV.PAYMENTS_ENABLED,
  );
  const free = due <= 0;
  // Non nul seulement quand l'offre etait payante ET que les paiements sont fermes :
  // une offre reellement gratuite n'a aucune raison d'afficher un avertissement.
  const paymentsNotice =
    amountDue(offer.kind, offer.unitPrice, partySize, offer.depositRate) > 0
      ? paymentsClosedNotice('offer', ENV.PAYMENTS_ENABLED)
      : null;
  const confirmed = booking?.status === 'CONFIRMED' || booking?.status === 'COMPLETED';
  /**
   * Ce qui reste à régler sur place (T2-B 3.2, règle de CP).
   *
   * <p>Non nul seulement quand l'offre est payante : les paiements étant fermés,
   * rien n'a été encaissé, et le montant est dû à l'arrivée. Une offre
   * réellement gratuite n'affiche aucune ligne de montant.</p>
   */
  const payableOnSite = amountDue(offer.kind, offer.unitPrice, partySize, offer.depositRate);
  const pending = booking?.status === 'PENDING' || booking?.paymentStatus === 'AUTHORIZATION_PENDING';
  const failed = booking?.status === 'CANCELLED' || booking?.paymentStatus === 'FAILED';

  const submit = async (payment?: MobileMoneyPaymentValues) => {
    if (!slot) return;
    const signature = `${slot.id}:${partySize}:${payment?.operator ?? ''}:${payment?.phoneNumber ?? ''}`;
    if (attempt.current?.signature !== signature) {
      attempt.current = { signature, key: createIdempotencyKey() };
    }
    setFailure(null);
    try {
      const result = await book.mutateAsync({
        slotId: slot.id,
        partySize,
        ...(payment ? { operator: payment.operator, phoneNumber: payment.phoneNumber } : {}),
        idempotencyKey: attempt.current.key,
      });
      setCreated(result);
      setBookingId(result.id);
      if (result.status === 'PENDING' || result.paymentStatus === 'AUTHORIZATION_PENDING') {
        setTimedOut(false);
        setShouldPoll(true);
      }
    } catch (error) {
      setFailure({ cause: error });
    }
  };

  const retry = () => {
    attempt.current = null;
    setBookingId('');
    setCreated(null);
    setShouldPoll(false);
    setTimedOut(false);
    setFailure(null);
  };

  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-3 pt-2">
        <TouchableOpacity
          onPress={() => router.back()}
          accessibilityRole="button"
          accessibilityLabel={t('common.back')}
          className="mr-3 h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
        >
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        <Text className="text-lg font-extrabold" style={{ color: colors.text }}>{t('offers.summary')}</Text>
      </View>

      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ padding: 16, paddingBottom: 40 }}>
        <View
          className="p-4"
          style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
        >
          <Text className="text-base font-extrabold" style={{ color: colors.text }}>{offer.title}</Text>
          {offer.locationName ? (
            <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{offer.locationName}</Text>
          ) : null}
          <View className="mt-3 gap-2">
            <Line
              label={t('offers.slot')}
              value={slot
                ? `${formatDateTime(slot.startsAt, language)} → ${formatTime(slot.endsAt, language)}`
                : t('offers.slotNotFound')}
            />
            <Line label={table ? t('offers.covers') : t('offers.people')} value={String(partySize)} />
            <Line
              label={free ? t('offers.toPay') : table ? t('offers.deposit') : t('offers.toPay')}
              value={free ? t('common.free') : formatPrice(due, language)}
            />
          </View>
          {table && !free ? (
            <Text className="mt-2 text-xs" style={{ color: colors.textMuted }}>
              {t('offers.depositNotice')}
            </Text>
          ) : null}
        </View>

        {!slot ? (
          <Text className="mt-4 text-sm" style={{ color: colors.danger }}>
            {t('offers.slotGone')}
          </Text>
        ) : null}

        <View
          className="mt-4 p-4"
          style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
        >
          <Text className="text-sm font-bold" style={{ color: colors.text }}>{t('offers.cancellationTerms')}</Text>
          <Text className="mt-1.5 text-xs leading-5" style={{ color: colors.textSecondary }}>
            {conditionsSentence({
              kind: offer.kind,
              cancellationWindow: offer.cancellationWindow,
              lateToleranceMinutes: offer.lateToleranceMinutes,
              paid: !free,
            })}
          </Text>

          {/* La case est obligatoire pour une réservation payante : une somme est en
              jeu, et l'acheteur doit avoir lu à quelles conditions. Une réservation
              gratuite n'a rien à faire accepter. */}
          {!free ? (
            <TouchableOpacity
              onPress={() => setAccepted((value) => !value)}
              disabled={Boolean(bookingId)}
              accessibilityRole="checkbox"
              accessibilityState={{ checked: accepted, disabled: Boolean(bookingId) }}
              className="mt-3 flex-row items-center"
              style={{ minHeight: 44 }}
            >
              <View
                className="h-6 w-6 items-center justify-center"
                style={{
                  borderRadius: 12,
                  borderWidth: 1.5,
                  borderColor: accepted ? colors.primary : colors.border,
                  backgroundColor: accepted ? colors.primary : 'transparent',
                }}
              >
                {accepted ? <Icon library="feather" name="check" size={14} color="#FFFFFF" /> : null}
              </View>
              <Text className="ml-3 flex-1 text-xs" style={{ color: colors.text }}>
                {t('offers.acceptTerms')}
              </Text>
            </TouchableOpacity>
          ) : null}
        </View>

        {!bookingId && slot && !free ? (
          <View className="mt-5">
            <MobileMoneyForm
              amount={due}
              currency={offer.currency}
              itemLabel={offer.title}
              submitLabel={t('offers.payAndBook')}
              isSubmitting={book.isPending}
              disabled={!accepted}
              onSubmit={submit}
            />
            {!accepted ? (
              <Text className="mt-2 text-xs" style={{ color: colors.textMuted }}>
                {t('offers.tickTermsFirst')}
              </Text>
            ) : null}
          </View>
        ) : null}

        {/* R2 lot B : l'offre etait payante, les paiements sont fermes. Le message dit
            ce qui est possible -- reserver sans acompte -- et non seulement ce qui ne
            l'est pas. */}
        {!bookingId && slot && paymentsNotice ? (
          <View className="mt-5 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
            <Text className="text-sm" style={{ color: colors.text }}>{paymentsNotice}</Text>
          </View>
        ) : null}

        {!bookingId && slot && free ? (
          <View className="mt-5">
            <Button label={t('offers.book')} isLoading={book.isPending} onPress={() => void submit()} />
          </View>
        ) : null}

        {failure ? (
          <View className="mt-4 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
            <Text className="text-sm" style={{ color: colors.danger }}>{getUserMessage(failure.cause)}</Text>
            <View className="mt-3">
              <Button label={t('common.retry')} variant="outline" onPress={retry} />
            </View>
          </View>
        ) : null}

        {pending && !timedOut ? (
          <Status
            color="#F59E0B"
            title={t('events.paymentPendingTitle')}
            detail={t('offers.confirmOnPhone')}
          />
        ) : null}

        {timedOut ? (
          <View>
            <Status
              color={colors.primary}
              title={t('offers.confirmationDelayed')}
              detail={t('offers.paymentPending')}
            />
            <View className="mt-3">
              <Button
                label={t('offers.seeMyBookings')}
                variant="outline"
                onPress={() => router.replace('/(profile)/reservations')}
              />
            </View>
          </View>
        ) : null}

        {failed ? (
          <View>
            <Status color={colors.danger} title={t('offers.paymentFailed')} detail={t('offers.noBookingConfirmed')} />
            <View className="mt-3">
              <Button label={t('common.retry')} onPress={retry} />
            </View>
          </View>
        ) : null}

      </ScrollView>

      {/* T2-B 3.2. La confirmation est une MODALE, et non plus un bloc au bas
          d'un formulaire.

          Le serveur confirmait pourtant bien : quand aucun paiement n'est dû —
          c'est-à-dire toujours, puisque les paiements sont fermés —
          `BookingApplicationService` appelle `booking.confirm()` dans la même
          transaction et rend un statut `CONFIRMED`. Mais l'application affichait
          cette confirmation EN BAS d'un écran défilant, après les blocs de
          paiement : sur un formulaire rempli, rien ne changeait à l'endroit où
          la personne regardait. D'où « aucune confirmation visible ».

          Aucune modale si le serveur refuse : les blocs d'erreur ci-dessus
          restent inchangés, et portent le message du serveur. */}
      <Modal visible={Boolean(confirmed && booking)} transparent animationType="fade" onRequestClose={() => router.replace('/(profile)/reservations')}>
        <View className="flex-1 items-center justify-center px-6" style={{ backgroundColor: 'rgba(0,0,0,0.5)' }}>
          <View className="w-full p-5" style={{ borderRadius: 12, backgroundColor: colors.surface }}>
            <View className="items-center">
              <Icon library="feather" name="check-circle" size={34} color="#22C55E" />
            </View>
            <Text className="mt-3 text-center text-xl font-extrabold" style={{ color: colors.text }}>{t('offers.bookingConfirmed')}</Text>
            {booking ? (
              <View className="mt-4 gap-2">
                <Line label={t('offers.offer')} value={offer.title} />
                {slot ? <Line label={t('events.date')} value={`${formatDateTime(slot.startsAt, language)} → ${formatTime(slot.endsAt, language)}`} /> : null}
                <Line label={t('offers.quantity')} value={String(partySize)} />
                {/* Règle de CP : les paiements sont fermés, donc une offre payante
                    se règle sur place. Une offre réellement gratuite ne dit rien. */}
                {payableOnSite > 0 ? <Line label={t('offers.amountOnSite')} value={formatPrice(payableOnSite, language)} /> : null}
                <Line label={t('offers.reference')} value={booking.reference} />
              </View>
            ) : null}
            <View className="mt-5 gap-3">
              <Button label={t('offers.seeMyBookings')} onPress={() => router.replace('/(profile)/reservations')} />
              <Button label={t('common.close')} variant="secondary" onPress={() => router.back()} />
            </View>
          </View>
        </View>
      </Modal>
    </SafeScreen>
  );
}

function Line({ label, value }: { label: string; value: string }) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="flex-row items-start gap-3">
      <Text className="text-xs" style={{ color: colors.textSecondary }}>{label}</Text>
      <Text className="flex-1 text-right text-xs font-bold" style={{ color: colors.text }}>{value}</Text>
    </View>
  );
}

function Status({ color, title, detail }: { color: string; title: string; detail: string }) {
  return (
    <View className="mt-5 p-4" style={{ borderRadius: 12, borderWidth: 1, borderColor: color }}>
      <Text className="text-sm font-bold" style={{ color }}>{title}</Text>
      <Text className="mt-1 text-xs leading-5" style={{ color }}>{detail}</Text>
    </View>
  );
}
