import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { Text, View } from 'react-native';
import { useThemeStore } from '@/features/theme/theme.store';
import type { TicketTypeResponse, TicketTypeStatus } from '@/features/ticketing/types';

function getStatus(translate: ReturnType<typeof useTypedT>): Record<TicketTypeStatus, { label: string; color: string }> {
  return {
  ACTIVE: { label: translate('partner.onSale'), color: '#22C55E' },
  SOLD_OUT: { label: translate('tickets.soldOut'), color: '#EF4444' },
  DRAFT: { label: translate('partner.draft'), color: '#71717A' },
  SALES_CLOSED: { label: translate('partner.salesClosed'), color: '#7C3AED' },
};
}
const money = { format: localized.formatNumber };

export function TicketTypeCard({ ticket }: { ticket: TicketTypeResponse }) {
  const translate = useTypedT();
  const STATUS = getStatus(translate);
  const colors = useThemeStore((state) => state.colors);
  const remaining = Math.max(0, ticket.quantityTotal - ticket.quantityReserved - ticket.quantitySold);
  const progress = ticket.quantityTotal ? ticket.quantitySold / ticket.quantityTotal * 100 : 0;
  const status = STATUS[ticket.status as keyof ReturnType<typeof getStatus>] ?? { label: ticket.status, color: colors.textMuted };
  return (
    <View className="mb-3 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
      <View className="flex-row items-center justify-between"><Text className="text-base font-extrabold" style={{ color: colors.text }}>{ticket.name}</Text><View className="rounded-full px-2.5 py-1" style={{ backgroundColor: `${status.color}20` }}><Text className="text-[10px] font-bold" style={{ color: status.color }}>{status.label}</Text></View></View>
      <Text className="mt-1 text-sm font-bold text-[#EF4444]">{money.format(ticket.price)} FCFA</Text>
      <View className="mt-4 flex-row justify-between"><Small label={translate('partner.inventory')} value={ticket.quantityTotal} /><Small label={translate('partner.sold2')} value={ticket.quantitySold} /><Small label={translate('partner.remaining3')} value={remaining} /></View>
      <View className="mt-3 h-2 overflow-hidden rounded-full" style={{ backgroundColor: colors.elevated }}><View className="h-full rounded-full bg-[#EF4444]" style={{ width: `${Math.min(100, progress)}%` }} /></View>
      <Text className="mt-3 text-[11px]" style={{ color: colors.textMuted }}>{ticket.salesStartAt ?? translate('partner.noStartDate')} — {ticket.salesEndAt ?? translate('partner.noEndDate')}</Text>
      {ticket.accessZone ? <Text className="mt-1 text-[11px]" style={{ color: colors.textSecondary }}>{translate('partner.area')} {ticket.accessZone}</Text> : null}
    </View>
  );
}

function Small({ label, value }: { label: string; value: number }) { const colors = useThemeStore((state) => state.colors); return <View><Text className="text-[10px]" style={{ color: colors.textMuted }}>{label}</Text><Text className="mt-0.5 text-sm font-bold" style={{ color: colors.text }}>{value}</Text></View>; }
