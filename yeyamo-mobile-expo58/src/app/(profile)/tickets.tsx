import { useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { FlatList, Text, TouchableOpacity, View } from 'react-native';
import { useRouter, type Href } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { FilterChips } from '@/components/partner-dashboard/PartnerPage';
import { TicketCard } from '@/components/profile/TicketCard';
import { useMyTickets } from '@/features/ticketing/useTicketing';
import { useThemeStore } from '@/features/theme/theme.store';
import type { TicketStatus } from '@/features/ticketing/types';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/ViewStates';

/**
 * Deux onglets, « Actifs » et « Passés » (T2-C 3, étape 7).
 *
 * <p>Il y en avait trois : « À venir », « Utilisés », « Passés ». « Utilisés »
 * méritait sa place quand un billet scanné était un état à part entière ; pour
 * la personne qui vient d'obtenir un billet, la question est plus simple — ce
 * billet sert-il encore, ou non. Un billet utilisé rejoint donc « Passés »,
 * avec les expirés et les annulés.</p>
 */
const TABS = ['active', 'past'] as const;
function getTabs(translate: ReturnType<typeof useTypedT>) {
  return [translate('partner.activeItems'), translate('profile.past')] as const;
}

/**
 * Ce que le serveur filtre, et ce que l'écran filtre ensuite.
 *
 * <p>« Actifs » demande `VALID` au serveur, donc une seule requête. « Passés »
 * ne peut pas être demandé en un filtre — il réunit quatre statuts plus les
 * billets utilisés — donc l'onglet charge tout et écarte les valides.</p>
 */
const SERVER_FILTER: Record<(typeof TABS)[number], TicketStatus | undefined> = { active: 'VALID', past: undefined };
const PAST: TicketStatus[] = ['USED', 'EXPIRED', 'CANCELLED', 'REFUNDED', 'REVOKED'];

export default function MyTicketsScreen() {
  const translate = useTypedT();
  const labels = getTabs(translate);
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const [tab, setTab] = useState<(typeof TABS)[number]>('active');
  const query = useMyTickets({ status: SERVER_FILTER[tab] });
  const tickets = tab === 'past' ? (query.data ?? []).filter((ticket) => PAST.includes(ticket.status)) : query.data ?? [];
  return <SafeScreen><View className="flex-row items-center px-4 pb-2 pt-2"><TouchableOpacity onPress={() => router.back()} className="mr-3 h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}><Icon name="arrow-back" size={22} color={colors.text} /></TouchableOpacity><Text className="text-xl font-extrabold" style={{ color: colors.text }}>{translate('profile.myTickets')}</Text></View>{query.isLoading ? <LoadingState label={translate('profile.loadingYourTickets')} /> : query.isError ? <ErrorState title={translate('profile.couldntLoadTickets')} message={translate('notifications.retry')} retry={() => void query.refetch()} /> : <FlatList data={tickets} keyExtractor={(item) => item.ticketId} renderItem={({ item }) => <TicketCard ticket={item} onPress={() => router.push(`/(profile)/ticket/${item.ticketId}` as Href)} />} contentContainerStyle={{ paddingHorizontal: 16, paddingBottom: 30, flexGrow: 1 }} refreshing={query.isRefetching} onRefresh={() => void query.refetch()} ListHeaderComponent={<FilterChips values={labels} selected={labels[TABS.indexOf(tab)]} onSelect={(value) => setTab(TABS[labels.indexOf(value)])} />} ListEmptyComponent={<EmptyState title={tab === 'active' ? translate('profile.noActiveTickets') : translate('profile.noPastTickets')} message={tab === 'active' ? translate('profile.yourTicketsWillAppearHereOnceYou') : translate('profile.usedAndExpiredTicketsWillAppearHere')} icon={<Icon name="ticket-outline" size={38} color={colors.textMuted} />} />} />}</SafeScreen>;
}
