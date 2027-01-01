import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { Text, TouchableOpacity, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import type { FinanceTransactionType, LedgerEntry } from '@/features/finance/types';
function getType(translate: ReturnType<typeof useTypedT>): Record<FinanceTransactionType, string> {
  return { SALE_CREDIT: translate('partner.sale'), PLATFORM_COMMISSION: translate('partner.platformFee'), REFUND_DEBIT: translate('partner.refund'), ADJUSTMENT: translate('partner.adjustment'), PAYOUT: translate('partner.payout'), CHARGEBACK: translate('partner.chargeback') };
}
export function TransactionCard({ transaction, onPress }: { transaction: LedgerEntry; onPress: () => void }) {
  const translate = useTypedT();
  const TYPE = getType(translate); const colors = useThemeStore((state) => state.colors); const debit = transaction.amount < 0; return <TouchableOpacity onPress={onPress} className="mb-3 flex-row items-center rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}><View className="h-11 w-11 items-center justify-center rounded-xl bg-[#FEE2E2]"><Icon name={transaction.transactionType === 'REFUND_DEBIT' ? 'return-down-back' : 'receipt-outline'} size={21} color={colors.primary} /></View><View className="ml-3 min-w-0 flex-1"><Text className="font-bold" style={{ color: colors.text }}>{TYPE[transaction.transactionType]}</Text><Text className="mt-0.5 text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>{transaction.reason}</Text><Text className="mt-1 text-[10px]" style={{ color: colors.textMuted }}>{transaction.reference} · {localized.formatDate(new Date(transaction.occurredAt))}</Text></View><Text className="font-extrabold" style={{ color: debit ? '#EF4444' : colors.text }}>{localized.formatNumber(transaction.amount)} {transaction.currency}</Text></TouchableOpacity>; }
