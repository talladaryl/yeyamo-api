import { useTypedT } from '@/features/language/useT';
import { useEffect, useRef, useState } from 'react';
import { FlatList, Text, TouchableOpacity, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { useRouter } from 'expo-router';
import { ReservationCard } from '@/components/profile/ReservationCard';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/ViewStates';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { useCancelUserReservation, useUserReservations } from '@/features/profile/useProfile';
import { useThemeStore } from '@/features/theme/theme.store';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { createIdempotencyKey } from '@/services/api/contracts';

/**
 * Les etats montres par l'onglet « Confirmees ».
 *
 * <p>Les trois etats de P5 y entrent : une reservation controlee a l'entree, ou dont
 * l'absence a ete constatee, a bien eu lieu. Sans cela, elle disparaissait des deux
 * onglets.</p>
 */
const CONFIRMED_TAB = new Set(['confirmed', 'checked_in', 'completed', 'no_show']);

export default function ReservationsScreen() {
  const translate = useTypedT();
  const router = useRouter(); const colors = useThemeStore((state) => state.colors); const [activeTab, setActiveTab] = useState<'confirmed' | 'pending'>('confirmed'); const [cancellingId, setCancellingId] = useState<string | null>(null); const [cancellationReason, setCancellationReason] = useState(''); const cancellationKey = useRef<string | null>(null); const query = useUserReservations(); const cancel = useCancelUserReservation(); const reservations = query.data?.pages.flatMap((page) => page.content) ?? []; const filtered = reservations.filter((reservation) => (activeTab === 'pending' ? reservation.status === 'pending' : CONFIRMED_TAB.has(reservation.status)));
  useEffect(() => { if (cancellingId) cancellationKey.current = createIdempotencyKey(); }, [cancellingId]);
  const confirmCancellation = () => { if (!cancellingId || !cancellationReason.trim()) return; cancel.mutate({ id: cancellingId, reason: cancellationReason.trim(), idempotencyKey: cancellationKey.current ?? createIdempotencyKey() }, { onSuccess: () => { cancellationKey.current = null; setCancellingId(null); setCancellationReason(''); } }); };
  const cancellationForm = cancellingId ? <View className="mx-4 mb-3 rounded-xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}><Text className="text-sm font-bold" style={{ color: colors.text }}>{translate('profile.reasonForCancellation')}</Text><Input value={cancellationReason} onChangeText={setCancellationReason} placeholder={translate('profile.enterTheReasonRequestedByTheBooking')} multiline containerClassName="mt-3" error={cancel.isError ? translate('profile.couldntCancelTryAgain') : undefined} /><View className="mt-3 flex-row justify-end gap-2"><Button label={translate('common.close')} variant="secondary" onPress={() => { setCancellingId(null); setCancellationReason(''); }} /><Button label={translate('common.confirm')} disabled={!cancellationReason.trim()} isLoading={cancel.isPending} onPress={confirmCancellation} /></View></View> : null;
  return <SafeScreen><Header title={translate('partner.myBookings')} onBack={() => router.back()} /><View className="flex-row border-b px-4 pt-4" style={{ borderColor: colors.border }}><Tab label={translate('profile.confirmed')} active={activeTab === 'confirmed'} onPress={() => setActiveTab('confirmed')} /><Tab label={translate('profile.pending')} active={activeTab === 'pending'} onPress={() => setActiveTab('pending')} /></View>{cancellationForm}{query.isLoading ? <LoadingState label={translate('profile.loadingYourBookings')} /> : query.isError ? <ErrorState title={translate('profile.couldntLoadBookings')} message={translate('notifications.retry')} retry={() => void query.refetch()} /> : filtered.length ? <FlatList data={filtered} keyExtractor={(item) => item.id.toString()} contentContainerStyle={{ padding: 16 }} refreshing={query.isRefetching} onRefresh={() => void query.refetch()} onEndReached={() => { if (query.hasNextPage && !query.isFetchingNextPage) void query.fetchNextPage(); }} onEndReachedThreshold={0.35} ListFooterComponent={query.isFetchingNextPage ? <View className="py-4"><LoadingState label={translate('profile.loadingBookings')} /></View> : null} renderItem={({ item }) => <ReservationCard reservation={item} onPress={item.offer_id ? () => router.push(`/(bookings)/reservation/${item.id}`) : undefined} onRequestCancellation={item.offer_id ? undefined : () => { setCancellingId(String(item.id)); setCancellationReason(''); }} />} /> : <EmptyState title={activeTab === 'confirmed' ? translate('profile.noConfirmedBookings') : translate('profile.noPendingBookings')} message={translate('profile.yourBookingsWillAppearHere')} icon={<Ionicons name="calendar-outline" size={64} color={colors.textMuted} />} />}</SafeScreen>;
}

function Header({ title, onBack }: { title: string; onBack: () => void }) {
  const translate = useTypedT(); const colors = useThemeStore((state) => state.colors); return <View className="flex-row items-center justify-between border-b px-4 py-3" style={{ borderColor: colors.border }}><TouchableOpacity onPress={onBack} className="-ml-2 p-2" accessibilityRole="button" accessibilityLabel={translate('common.back')}><Ionicons name="chevron-back" size={24} color={colors.text} /></TouchableOpacity><Text className="text-xl font-bold" style={{ color: colors.text }}>{title}</Text><View className="w-10" /></View>; }
function Tab({ label, active, onPress }: { label: string; active: boolean; onPress: () => void }) { const colors = useThemeStore((state) => state.colors); return <TouchableOpacity onPress={onPress} className="flex-1 border-b-2 pb-3" style={{ borderColor: active ? colors.primary : 'transparent' }} accessibilityRole="tab" accessibilityState={{ selected: active }}><Text className="text-center font-semibold" style={{ color: active ? colors.primary : colors.textSecondary }}>{label}</Text></TouchableOpacity>; }
