import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { Text, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import type { DiscountType, Promotion, PromotionStatus } from '@/features/promotions/types';

function getStatus(translate: ReturnType<typeof useTypedT>): Record<PromotionStatus, { label: string; color: string }> {
  return { ACTIVE: { label: translate('profile.activeNow'), color: '#22C55E' }, SCHEDULED: { label: translate('partner.scheduled'), color: '#F59E0B' }, COMPLETED: { label: translate('booking.ended'), color: '#71717A' } };
}
function getDiscount(translate: ReturnType<typeof useTypedT>): Record<DiscountType, (value: number) => string> {
  return { PERCENTAGE: (value) => `-${value} %`, FIXED_AMOUNT: (value) => `-${localized.formatNumber(value)} FCFA`, FREE_SERVICE_FEE: () => translate('partner.feesWaived') };
}

export function PromotionCard({ promotion }: { promotion: Promotion }) {
  const translate = useTypedT();
  const STATUS = getStatus(translate);
  const DISCOUNT = getDiscount(translate);
  const colors = useThemeStore((state) => state.colors); const status = STATUS[promotion.status]; const progress = promotion.globalLimit ? promotion.usageCount / promotion.globalLimit * 100 : 0;
  return <View className="mb-3 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}><View className="flex-row items-start justify-between"><View className="flex-1"><Text className="text-base font-extrabold" style={{ color: colors.text }}>{promotion.name}</Text><View className="mt-2 self-start rounded-lg bg-[#EF444420] px-2.5 py-1"><Text className="font-bold text-[#EF4444]">{promotion.code}</Text></View></View><View className="rounded-full px-2.5 py-1" style={{ backgroundColor: `${status.color}20` }}><Text className="text-[10px] font-bold" style={{ color: status.color }}>{status.label}</Text></View></View><Text className="mt-3 text-lg font-extrabold text-[#EF4444]">{DISCOUNT[promotion.discountType](promotion.value)}</Text><View className="mt-3 flex-row items-center gap-1"><Icon name="calendar-outline" size={13} color={colors.textSecondary} /><Text className="text-xs" style={{ color: colors.textSecondary }}>{promotion.startsAt} — {promotion.endsAt}</Text></View><View className="mt-4 flex-row justify-between"><Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('partner.usage')}</Text><Text className="text-xs font-bold" style={{ color: colors.text }}>{promotion.usageCount} / {promotion.globalLimit}</Text></View><View className="mt-2 h-2 overflow-hidden rounded-full" style={{ backgroundColor: colors.elevated }}><View className="h-full rounded-full bg-[#EF4444]" style={{ width: `${Math.min(100, progress)}%` }} /></View></View>;
}
