import { useTypedT } from '@/features/language/useT';
import { Image, Text, TouchableOpacity, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { mediaThumbnailUrl } from '@/services/api/contracts';
import { ticketCategoryColor, ticketCategoryLabel } from '@/features/ticketing/ticket-category';
import {
  ticketEventName,
  ticketStatusLabel,
  ticketStatusTone,
  ticketWhen,
} from '@/features/ticketing/ticket-presentation';
import type { StatusTone } from '@/features/profile/reservation-card';
import type { TicketSummary } from '@/features/ticketing/types';

/**
 * La carte d'un billet (F3.1).
 *
 * <p>Elle annoncait « Billet », puis le numero de serie, puis l'identifiant de
 * l'evenement, et datait le billet de son EMISSION. Elle porte maintenant le nom
 * de l'evenement, sa couverture et l'heure de la seance ; le numero de serie
 * passe en second et plus petit, comme le code d'une reservation.</p>
 */
export function TicketCard({ ticket, onPress }: { ticket: TicketSummary; onPress: () => void }) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const tones: Record<StatusTone, { text: string; background: string }> = {
    success: { text: colors.success, background: colors.successSoft },
    warning: { text: colors.warning, background: colors.warningSoft },
    danger: { text: colors.danger, background: colors.dangerSoft },
    neutral: { text: colors.textSecondary, background: colors.elevated },
  };
  const tone = tones[ticketStatusTone(ticket.status)];
  const cover = ticket.eventCoverMediaId ? mediaThumbnailUrl(ticket.eventCoverMediaId) : null;
  return <TouchableOpacity onPress={onPress} activeOpacity={0.8} className="mb-3 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}><View className="flex-row items-start gap-3">{cover ? <Image source={{ uri: cover }} className="h-16 w-16 rounded-xl" resizeMode="cover" /> : <View className="h-16 w-16 items-center justify-center rounded-xl" style={{ backgroundColor: colors.elevated }}><Icon name="ticket-outline" size={22} color={colors.textMuted} /></View>}<View className="flex-1"><View className="flex-row"><View className="px-2 py-1" style={{ borderRadius: 12, backgroundColor: ticketCategoryColor(ticket.category) }}><Text className="text-[10px] font-extrabold" style={{ color: colors.onPrimary }}>{ticketCategoryLabel(ticket.category)}</Text></View></View><Text className="mt-2 text-base font-extrabold" style={{ color: colors.text }} numberOfLines={2}>{ticketEventName(ticket.eventTitle)}</Text><Text className="mt-1 text-xs" style={{ color: colors.textMuted }} numberOfLines={1}>{translate('profile.admissionTicket')} {ticket.serialNumber}</Text></View><View className="rounded-full px-2.5 py-1" style={{ backgroundColor: tone.background }}><Text className="text-[10px] font-bold" style={{ color: tone.text }}>{ticketStatusLabel(ticket.status)}</Text></View></View><View className="mt-3 flex-row items-center gap-2"><Icon name="calendar-outline" size={14} color={colors.textSecondary} /><Text className="flex-1 text-xs" style={{ color: colors.textSecondary }} numberOfLines={1}>{ticketWhen(ticket.eventStartsAt, ticket.issuedAt)}</Text></View></TouchableOpacity>;
}
