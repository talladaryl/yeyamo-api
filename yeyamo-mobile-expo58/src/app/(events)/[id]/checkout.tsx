import { useTypedT as useT, useAppLanguage } from '@/features/language/useT';
import { formatNumber } from '@/features/language/format';
import { useEffect, useRef, useState } from 'react';
import { Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { MobileMoneyForm, type MobileMoneyPaymentValues } from '@/components/payment/MobileMoneyForm';
import { PAYMENTS_CLOSED_NOTICE, paidTicketsAllowed } from '@/features/payments/payments';
import ENV from '@/config/env';
import { useQueryClient } from '@tanstack/react-query';
import { useAppIsActive } from '@/hooks/useAppIsActive';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useAvailableTicketTypes, useCreateTicketOrder, useTicketOrderStatus, ticketingKeys } from '@/features/ticketing/useTicketing';
import { useThemeStore } from '@/features/theme/theme.store';
import { getUserMessage, normalizeApiError } from '@/services/api/errors';
import type { TicketOrderResponse } from '@/features/ticketing/types';

const terminalOrderStatuses = ['PAID', 'ISSUED', 'CANCELLED', 'EXPIRED', 'REFUNDED'];

export default function EventTicketCheckoutScreen() {
  const t = useT();
  const language = useAppLanguage();
  const { id = '', ticketId = '' } = useLocalSearchParams<{ id: string; ticketId: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const available = useAvailableTicketTypes(id);
  const createOrder = useCreateTicketOrder(id);
  const [quantity, setQuantity] = useState(1);
  const [orderId, setOrderId] = useState('');
  const [createdOrder, setCreatedOrder] = useState<TicketOrderResponse | null>(null);
  const [secondsLeft, setSecondsLeft] = useState<number | null>(null);
  const [shouldPoll, setShouldPoll] = useState(false);
  const [pollingTimedOut, setPollingTimedOut] = useState(false);
  /**
   * Secondes passees en attente, pour l'avertissement de 60 s.
   *
   * <p>Au-dela d'une minute, la personne commence a se demander si elle doit
   * recommencer. Lui dire que l'operateur annulera de lui-meme au bout de dix
   * minutes evite un second paiement — le plus couteux des malentendus.</p>
   */
  const [waitedSeconds, setWaitedSeconds] = useState(0);
  const orderQuery = useTicketOrderStatus(orderId, shouldPoll);
  const order = orderQuery.data ?? createdOrder;
  const ticket = available.data?.tickets.find((item) => item.id === ticketId);

  /**
   * Un billet gratuit : aucun formulaire de paiement, aucun operateur, aucun numero.
   *
   * <p>Le prix affiche vient du serveur ; c'est lui qui decide du total. Quand ce
   * total est nul, ticket-service emet les billets sur place et ne publie aucune
   * demande de paiement — l'ecran n'a donc rien a demander.</p>
   */
  const free = (ticket?.price ?? 0) === 0;
  // R2 lot B : faux en V1. Un billet gratuit reste commandable, avec le plafond
  // existant de 10 par compte et par evenement.
  const paidTicketsOpen = paidTicketsAllowed(ENV.PAYMENTS_ENABLED);

  useEffect(() => {
    if (!order?.expiresAt || ['PAID', 'ISSUED'].includes(order.status)) return undefined;
    const update = () => setSecondsLeft(Math.max(0, Math.floor((new Date(order.expiresAt).getTime() - Date.now()) / 1000)));
    update();
    const timer = setInterval(update, 1_000);
    return () => clearInterval(timer);
  }, [order?.expiresAt, order?.status]);

  /**
   * Relit le statut, sans relancer de paiement.
   *
   * <p>Le paiement initial peut encore aboutir chez l'operateur : en relancer
   * un second ferait payer deux fois. Cette action ne fait qu'interroger, et
   * rouvre la fenetre de sondage pour trois minutes de plus.</p>
   */
  const checkAgain = () => {
    setPollingTimedOut(false);
    setShouldPoll(true);
    void orderQuery.refetch();
  };

  useEffect(() => {
    if (!shouldPoll) {
      setWaitedSeconds(0);
      return undefined;
    }
    const timer = setInterval(() => setWaitedSeconds((value) => value + 1), 1_000);
    return () => clearInterval(timer);
  }, [shouldPoll]);

  // Trois minutes d'attente active, comme le demande X7 : au-dela, on cesse
  // d'interroger et on propose « Verifier a nouveau », plutot que de sonder
  // indefiniment la batterie et le forfait de la personne.
  useEffect(() => {
    if (!shouldPoll) return undefined;
    const timer = setTimeout(() => {
      setShouldPoll(false);
      setPollingTimedOut(true);
    }, 3 * 60 * 1000);
    return () => clearTimeout(timer);
  }, [shouldPoll]);

  // Le retour d'arriere-plan declenche une lecture immediate. C'est le moment
  // qui compte : la personne vient de quitter l'application pour composer son
  // code secret sur l'ecran de son operateur, et revient. Attendre le prochain
  // tour de 3 s lui montrerait encore « en attente » alors que c'est fait.
  const appIsActive = useAppIsActive();
  const wasBackground = useRef(false);
  useEffect(() => {
    if (!appIsActive) {
      wasBackground.current = true;
      return;
    }
    if (!wasBackground.current) return;
    wasBackground.current = false;
    if (!orderId) return;
    void orderQuery.refetch();
  }, [appIsActive, orderId, orderQuery]);

  useEffect(() => {
    if (order && terminalOrderStatuses.includes(order.status)) {
      setShouldPoll(false);
    }
  }, [order]);

  /**
   * A la confirmation : on invalide **la seule** requete des billets.
   *
   * <p>Pas `queryClient.clear()`, ni une invalidation large : la personne vient
   * de payer et regarde son ecran. Vider le cache rechargerait le Feed, les
   * sorties et la messagerie en meme temps, sur une connexion mobile, pour
   * afficher un billet. Seule `ticketingKeys.mine` doit repartir.</p>
   */
  const queryClient = useQueryClient();
  useEffect(() => {
    if (order?.status !== 'PAID' && order?.status !== 'ISSUED') return;
    void queryClient.invalidateQueries({ queryKey: [...ticketingKeys.all, 'mine'] });
    // Un billet gratuit est confirme sans attente : l'ecran l'affiche lui-meme,
    // avec son lien vers « Mes billets ». Une alerte par-dessus serait de trop.
    if (free) return;
    Alert.alert(t('events.paymentConfirmed'), t('events.ticketInMyTickets'), [
      { text: t('events.later'), style: 'cancel' },
      { text: t('events.seeMyTicket'), onPress: () => router.push('/(profile)/tickets') },
    ]);
  }, [order?.status, queryClient, router, free, t]);

  const submit = async (payment?: MobileMoneyPaymentValues) => {
    if (!ticket) return;
    try {
      const created = await createOrder.mutateAsync({
        ticketTypeId: ticket.id,
        quantity,
        ...(payment ?? {}),
      });
      setCreatedOrder(created);
      setOrderId(created.orderId);
      setPollingTimedOut(false);
      setShouldPoll(!terminalOrderStatuses.includes(created.status));
    } catch (error) {
      const apiError = normalizeApiError(error);
      if (apiError.status === 409) {
        Alert.alert(t('tickets.stockUnavailable'), t('events.stockChanged'));
        void available.refetch();
        return;
      }
      Alert.alert(t('tickets.orderFailed'), getUserMessage(apiError));
    }
  };

  const resetOrder = () => {
    setOrderId('');
    setCreatedOrder(null);
    setShouldPoll(false);
    setPollingTimedOut(false);
    setSecondsLeft(null);
  };

  // Paiement encaisse mais place perdue : ticket-service pose cet etat quand
  // un paiement reussit apres que le balayage a rendu les places. L'argent est
  // pris, le billet ne sera pas emis, et le remboursement est manuel en V1 --
  // d'ou l'orientation vers l'assistance plutot qu'un delai promis.
  const refundRequired = order?.paymentStatus === 'REFUND_REQUIRED';
  const pending = !refundRequired
    && (order?.status === 'AWAITING_PAYMENT' || order?.paymentStatus === 'PENDING');
  const failed = !refundRequired
    && (order?.paymentStatus === 'FAILED' || order?.status === 'CANCELLED');
  const expired = order?.status === 'EXPIRED' || secondsLeft === 0;

  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-3 pt-2"><TouchableOpacity onPress={() => router.back()} className="mr-3 h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}><Icon name="arrow-back" size={22} color={colors.text} /></TouchableOpacity><View><Text className="text-xl font-extrabold" style={{ color: colors.text }}>{t('events.finalizePurchase')}</Text><Text className="text-xs" style={{ color: colors.textSecondary }}>{available.data?.eventName ?? t('events.header')}</Text></View></View>
      <ScrollView keyboardShouldPersistTaps="handled" className="flex-1" contentContainerStyle={{ paddingHorizontal: 16, paddingTop: 12, paddingBottom: 32 }}>
        <View className="rounded-2xl border p-5" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
          <Text className="text-xs uppercase" style={{ color: colors.textMuted }}>{t('events.selectedTicket')}</Text>
          <Text className="mt-2 text-lg font-extrabold" style={{ color: colors.text }}>{ticket?.name ?? t('tickets.unavailable')}</Text>
          <View className="mt-4 flex-row items-center justify-between"><Text style={{ color: colors.textSecondary }}>{t('events.quantity')}</Text><View className="flex-row items-center gap-4"><TouchableOpacity disabled={quantity <= 1 || Boolean(orderId)} onPress={() => setQuantity((value) => Math.max(1, value - 1))}><Icon name="remove-circle-outline" size={26} color={colors.text} /></TouchableOpacity><Text className="font-bold" style={{ color: colors.text }}>{quantity}</Text><TouchableOpacity disabled={quantity >= (ticket?.remaining ?? 1) || Boolean(orderId)} onPress={() => setQuantity((value) => value + 1)}><Icon name="add-circle-outline" size={26} color={colors.text} /></TouchableOpacity></View></View>
          <View className="mt-5 flex-row justify-between border-t pt-4" style={{ borderColor: colors.border }}><Text style={{ color: colors.textSecondary }}>{t('events.indicativeUnitPrice')}</Text><Text className="font-extrabold" style={{ color: colors.text }}>{ticket ? (ticket.price === 0 ? t('common.free') : `${formatNumber(ticket.price, language)} ${available.data?.currency ?? 'XAF'}`) : '—'}</Text></View>
          {order ? <View className="mt-3 border-t pt-3" style={{ borderColor: colors.border }}><Text className="text-xs" style={{ color: colors.textMuted }}>{t('events.totalFromBackend')}</Text><Text className="mt-1 text-lg font-extrabold" style={{ color: colors.text }}>{formatNumber(order.totalAmount, language)} {order.currency}</Text></View> : null}
        </View>

        {!orderId && free ? <View className="mt-5">
          <View className="rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
            <Text className="text-sm font-bold" style={{ color: colors.text }}>{t('events.freeTicket')}</Text>
            <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
              {t('events.noPaymentAsked')}
            </Text>
          </View>
          <View className="mt-3">
            <Button label={t('events.book')} isLoading={createOrder.isPending} disabled={!ticket?.available || createOrder.isPending} onPress={() => void submit()} />
          </View>
        </View> : null}
        {/* R2 lot B : la V1 ne vend AUCUN billet payant. Contrairement a une offre,
            un billet payant n'est pas offert sans paiement -- ce serait donner le
            billet. Le parcours s'arrete donc ici, en disant que les billets gratuits
            du meme evenement restent disponibles. Le serveur refuse de son cote
            (422 PAID_TICKETS_DISABLED) : les deux barrieres sont independantes. */}
        {!orderId && !free && !paidTicketsOpen ? <View className="mt-5">
          <View className="rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
            <Text className="text-sm font-bold" style={{ color: colors.text }}>{t('events.paidTicketUnavailable')}</Text>
            <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{PAYMENTS_CLOSED_NOTICE.paidTicket}</Text>
          </View>
          <View className="mt-3"><Button label={t('events.seeEventTickets')} variant="outline" onPress={() => router.back()} /></View>
        </View> : null}
        {!orderId && !free && paidTicketsOpen ? <View className="mt-5"><MobileMoneyForm amount={(ticket?.price ?? 0) * quantity} currency={available.data?.currency ?? 'XAF'} itemLabel={ticket ? `${ticket.name} × ${quantity}` : null} submitLabel={t('events.payAndCreateOrder')} isSubmitting={createOrder.isPending} disabled={!ticket?.available} onSubmit={submit} /></View> : null}
        {pending && !expired && !pollingTimedOut ? <Status color="#F59E0B" title={t('events.paymentPendingTitle')} detail={`${t('events.validateOnPhone')}${secondsLeft === null ? '' : t('events.reservationValidFor', { time: `${Math.floor(secondsLeft / 60)}:${String(secondsLeft % 60).padStart(2, '0')}` })}${waitedSeconds >= 60 ? t('events.autoCancelNotice') : ''}`} /> : null}
        {refundRequired ? <View>
          <Status color="#B45309" title={t('events.paidSeatGone')} detail={t('events.paidSeatGoneBody')} />
          <View className="mt-3"><Button label={t('events.contactSupport')} onPress={() => router.push('/(profile)/support')} /></View>
        </View> : null}
        {orderQuery.isError && !pollingTimedOut && !refundRequired ? <Status color={colors.primary} title={t('tickets.checkStopped')} detail={t('tickets.checkBody')} /> : null}
        {(order?.status === 'PAID' || order?.status === 'ISSUED') && free ? <View>
          <Status color="#22C55E" title={quantity > 1 ? t('tickets.booked', { quantity }) : t('events.ticketBooked')} detail={t('events.ticketsIssued')} />
          <View className="mt-3"><Button label={t('tickets.viewAll')} onPress={() => router.push('/(profile)/tickets')} /></View>
        </View> : null}
        {(order?.status === 'PAID' || order?.status === 'ISSUED') && !free ? <Status color="#22C55E" title={t('events.orderConfirmed')} detail={t('events.confirmationFromBackend')} /> : null}
        {failed ? <View><Status color={colors.primary} title={t('events.paymentFailed')} detail={t('events.noValidTicket')} /><View className="mt-3"><Button label={t('common.retry')} onPress={resetOrder} /></View></View> : null}
        {pollingTimedOut && !expired ? <View>
          <Status color="#F59E0B" title={t('events.paymentPending')} detail={t('events.operatorNotConfirmed')} />
          <View className="mt-3 flex-row gap-3">
            <View className="flex-1"><Button label={t('events.checkAgain')} onPress={checkAgain} isLoading={orderQuery.isFetching} /></View>
            <View className="flex-1"><Button label={t('common.close')} variant="outline" onPress={() => router.back()} /></View>
          </View>
        </View> : null}
        {expired ? <View><Status color={colors.primary} title={t('events.orderExpired')} detail={t('events.serverReservationExpired')} /><View className="mt-3"><Button label={t('common.retry')} onPress={resetOrder} /></View></View> : null}
        <Text className="mt-3 text-center text-xs" style={{ color: colors.textMuted }}>{t('events.serverDecides')}</Text>
      </ScrollView>
    </SafeScreen>
  );
}

function Status({ color, title, detail }: { color: string; title: string; detail: string }) {
  return <View className="mt-5 rounded-xl border p-4" style={{ borderColor: color }}><Text className="font-bold" style={{ color }}>{title}</Text><Text className="mt-1 text-xs" style={{ color }}>{detail}</Text></View>;
}
