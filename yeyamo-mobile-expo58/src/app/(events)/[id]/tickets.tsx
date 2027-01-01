import { useTypedT as useT, useAppLanguage } from '@/features/language/useT';
import { formatNumber } from '@/features/language/format';
import { FlatList, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter, type Href } from 'expo-router';
import { PostActionButton } from '@/components/ui/PostActionButton';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { useAvailableTicketTypes } from '@/features/ticketing/useTicketing';
import { useThemeStore } from '@/features/theme/theme.store';
import type { PublicTicketType } from '@/features/ticketing/types';
import { ticketingNotice, type TicketingNotice } from '@/features/ticketing/ticketing-notice';
import { Feather } from '@expo/vector-icons';

export default function PublicEventTicketsScreen() {
  const t = useT();
  const language = useAppLanguage();
  const { id = '' } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const query = useAvailableTicketTypes(id);
  /*
   * H2 1.2. Les quatre etats, decides par le serveur.
   *
   * Cet ecran disait « Aucun billet disponible » des que la liste revenait vide,
   * y compris pour un billet gratuit avec cinq cents places libres dont la
   * fenetre de vente etait fermee.
   */
  const notice = ticketingNotice(query.data, language);
  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-3 pt-2">
        <TouchableOpacity onPress={() => router.back()} className="mr-3 h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}><Icon name="arrow-back" size={22} color={colors.text} /></TouchableOpacity>
        <View className="flex-1"><Text className="text-xl font-extrabold" style={{ color: colors.text }}>{t('events.availableTickets')}</Text><Text numberOfLines={1} className="text-xs" style={{ color: colors.textSecondary }}>{query.data?.eventName ?? t('events.header')}</Text></View>
      </View>
      <FlatList
        data={query.data?.tickets ?? []}
        keyExtractor={(item) => item.id}
        renderItem={({ item }) => <PublicTicketCard ticket={item} currency={query.data?.currency ?? 'FCFA'} onPress={() => router.push(`/(events)/${id}/checkout?ticketId=${item.id}` as Href)} />}
        contentContainerStyle={{ padding: 16, flexGrow: 1 }}
        refreshing={query.isRefetching}
        onRefresh={query.refetch}
        ListEmptyComponent={<TicketingEmptyState notice={notice} />}
      />
    </SafeScreen>
  );
}

function PublicTicketCard({ ticket, currency, onPress }: { ticket: PublicTicketType; currency: string; onPress: () => void }) {
  const t = useT();
  const language = useAppLanguage();
  const colors = useThemeStore((state) => state.colors);
  return <View className="mb-3 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}><View className="flex-row items-start justify-between"><View className="flex-1"><Text className="text-base font-extrabold" style={{ color: colors.text }}>{ticket.name}</Text><Text className="mt-1 text-lg font-bold text-[#EF4444]">{ticket.price === 0 ? t('common.free') : `${formatNumber(ticket.price, language)} ${currency}`}</Text><Text className="mt-2 text-xs" style={{ color: colors.textSecondary }}>{t('tickets.remaining', { count: ticket.remaining })}</Text></View><Icon name="ticket-outline" size={25} color={colors.primary} /></View><View className="mt-4"><PostActionButton
    label={ticket.available ? (ticket.price === 0 ? t('events.bookThisTicket') : t('events.chooseThisTicket')) : t('common.unavailable')}
    icon="ticket"
    variant={ticket.available ? 'primary' : 'secondary'}
    disabled={!ticket.available}
    fullWidth
    onPress={onPress}
  /></View></View>;
}

/**
 * Ce que l'écran montre quand il n'y a rien à acheter (H2 1.2).
 *
 * <p>Quatre états, quatre messages : « Épuisé », « Ventes terminées », « Ventes
 * pas encore ouvertes », « Aucun billet proposé ». Jamais « aucun billet » pour
 * un billet qui existe.</p>
 */
function TicketingEmptyState({ notice }: { notice: TicketingNotice }) {
  const colors = useThemeStore((state) => state.colors);
  if (!notice.title) {
    return null;
  }
  return (
    <View className="items-center px-8 py-20">
      {notice.icon ? <Feather name={notice.icon as never} size={38} color={colors.textMuted} /> : null}
      <Text className="mt-3 text-base font-bold" style={{ color: colors.text }}>{notice.title}</Text>
      {notice.message ? (
        <Text className="mt-1 text-center text-sm" style={{ color: colors.textSecondary }}>{notice.message}</Text>
      ) : null}
    </View>
  );
}
