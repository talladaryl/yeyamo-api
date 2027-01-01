import { useTypedT } from '@/features/language/useT';
import { ActivityIndicator, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import QRCode from 'react-native-qrcode-svg';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { useTicket, useTicketQrCredential } from '@/features/ticketing/useTicketing';
import { useEventDetail } from '@/features/events/useEvents';
import { useThemeStore } from '@/features/theme/theme.store';
import { seatLabel, ticketEventName, ticketWhen } from '@/features/ticketing/ticket-presentation';
import { formatDoualaDay } from '@/features/partner-shared/douala-time';
import type { TicketStatus } from '@/features/ticketing/types';

function getStatus(translate: ReturnType<typeof useTypedT>): Record<TicketStatus, string> {
  return {
  PENDING_PAYMENT: translate('events.paymentPendingTitle'), VALID: translate('profile.valid'), USED: translate('profile.used'), CANCELLED: translate('partner.canceled'),
  REFUNDED: translate('profile.refunded'), EXPIRED: translate('profile.expired'), REVOKED: translate('profile.revoked'),
};
}

export default function TicketDetailScreen() {
  const translate = useTypedT();
  const STATUS = getStatus(translate);
  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const ticketQuery = useTicket(id);
  const ticket = ticketQuery.data;
  const eventQuery = useEventDetail(ticket?.eventId ?? '');
  const qrQuery = useTicketQrCredential(ticket?.status === 'VALID' ? id : '');
  const credential = qrQuery.data?.qrToken;
  /*
   * F3.2 : « Billet 2 sur 3 ». Le serveur emet depuis toujours un billet par
   * place, chacun avec son propre QR ; l'ecran ne le disait pas, et trois billets
   * d'une meme commande etaient indiscernables.
   */
  const seat = seatLabel(ticket?.seatIndex, ticket?.orderSize);

  if (ticketQuery.isLoading) return <SafeScreen><ActivityIndicator className="mt-20" color={colors.primary} /></SafeScreen>;
  if (ticketQuery.isError || !ticket) return <SafeScreen><State title={translate('profile.ticketNotFound')} onRetry={() => void ticketQuery.refetch()} /></SafeScreen>;

  return <SafeScreen><View className="flex-row items-center px-4 pb-3 pt-2"><TouchableOpacity onPress={() => router.back()} className="mr-3 h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}><Icon name="arrow-back" size={22} color={colors.text} /></TouchableOpacity><Text className="text-xl font-extrabold" style={{ color: colors.text }}>{translate('profile.myTicket')}</Text></View><ScrollView contentContainerStyle={{ padding: 16, paddingBottom: 36 }}><View className="overflow-hidden rounded-3xl bg-[#EF4444] p-5"><Text className="text-xs font-bold uppercase tracking-widest text-white/70">YeYamo Ticket</Text><Text className="mt-2 text-2xl font-extrabold text-white">{ticketEventName(ticket.eventTitle ?? eventQuery.data?.title)}</Text><Text className="mt-1 font-bold text-white/90">{STATUS[ticket.status]}{seat ? ` · ${seat}` : ''}</Text><View className="mt-5 gap-3"><Line label={translate('profile.session')} value={ticketWhen(ticket.eventStartsAt ?? eventQuery.data?.start_date, ticket.issuedAt)} /><Line label={translate('offers.reference')} value={ticket.serialNumber} /><Line label={translate('profile.issuedOn')} value={ticket.issuedAt ? formatDoualaDay(ticket.issuedAt) : translate('profile.pending')} />{ticket.usedAt ? <Line label={translate('profile.usedOn')} value={formatDoualaDay(ticket.usedAt)} /> : null}{ticket.cancelledAt ? <Line label={translate('profile.canceledOn')} value={formatDoualaDay(ticket.cancelledAt)} /> : null}{ticket.refundedAt ? <Line label={translate('profile.refundedOn')} value={formatDoualaDay(ticket.refundedAt)} /> : null}</View><View className="mt-6 items-center rounded-2xl bg-white p-5">{ticket.status !== 'VALID' ? <><Icon name="qr-code-outline" size={80} color={colors.textMuted} /><Text className="mt-3 text-center text-xs" style={{ color: colors.textSecondary }}>{translate('profile.noQrCodeAvailableForThisStatus')}</Text></> : qrQuery.isLoading ? <ActivityIndicator color={colors.text} /> : credential ? <QRCode value={credential} size={190} backgroundColor="#FFFFFF" color={colors.text} /> : <><Icon name="alert-circle-outline" size={54} color={colors.primary} /><Text className="mt-3 text-center text-xs" style={{ color: colors.textSecondary }}>{translate('profile.couldntLoadTheSecurePass')}</Text><TouchableOpacity onPress={() => void qrQuery.refetch()} className="mt-3 rounded-lg bg-[#EF4444] px-4 py-2"><Text className="font-bold text-white">{translate('common.retry')}</Text></TouchableOpacity></>}</View></View></ScrollView></SafeScreen>;
}

function Line({ label, value }: { label: string; value: string }) { return <View className="flex-row justify-between gap-3"><Text className="text-sm text-white/70">{label}</Text><Text className="flex-1 text-right font-bold text-white">{value}</Text></View>; }
function State({ title, onRetry }: { title: string; onRetry: () => void }) {
  const translate = useTypedT(); const colors = useThemeStore((state) => state.colors); return <View className="flex-1 items-center justify-center px-8"><Text style={{ color: colors.text }}>{title}</Text><TouchableOpacity onPress={onRetry} className="mt-4 rounded-xl bg-[#EF4444] px-4 py-3"><Text className="font-bold text-white">{translate('common.retry')}</Text></TouchableOpacity></View>; }
