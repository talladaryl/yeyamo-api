import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { Image } from 'expo-image';
import { Text, TouchableOpacity, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import type { Campaign, CampaignStatus } from '@/features/campaigns/types';

function getStatus(translate: ReturnType<typeof useTypedT>): Record<CampaignStatus, { label: string; color: string }> {
  return {
  DRAFT: { label: translate('partner.draft'), color: '#71717A' },
  PENDING_REVIEW: { label: translate('profile.pending'), color: '#F59E0B' },
  APPROVED: { label: translate('profile.approved'), color: '#22C55E' },
  ACTIVE: { label: translate('profile.activeNow'), color: '#22C55E' },
  PAUSED: { label: translate('partner.paused'), color: '#F59E0B' },
  COMPLETED: { label: translate('booking.ended'), color: '#7C3AED' },
  REJECTED: { label: translate('partner.rejected'), color: '#EF4444' },
  BUDGET_EXHAUSTED: { label: translate('partner.budgetSpent'), color: '#EF4444' },
};
}

const money = { format: localized.formatNumber };
const shortDate = { format: localized.formatDayMonthYear };

export function CampaignCard({ campaign, onPress }: { campaign: Campaign; onPress: () => void }) {
  const translate = useTypedT();
  const STATUS = getStatus(translate);
  const colors = useThemeStore((state) => state.colors);
  const status = STATUS[campaign.status];
  const progress = campaign.totalBudget > 0 ? Math.min(100, (campaign.amountSpent / campaign.totalBudget) * 100) : 0;
  const ctr = campaign.impressions > 0 ? (campaign.clicks / campaign.impressions) * 100 : 0;
  const performanceAvailable = campaign.performanceAvailable !== false;
  const remainingAmount = Math.max(0, campaign.totalBudget - campaign.amountSpent);

  return (
    <TouchableOpacity onPress={onPress} activeOpacity={0.8} className="mb-4 overflow-hidden rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
      <Image source={{ uri: campaign.visualUrl }} style={{ width: '100%', height: 132 }} contentFit="cover" transition={150} />
      <View className="p-4">
        <View className="flex-row items-start justify-between gap-3">
          <View className="min-w-0 flex-1">
            <Text className="text-base font-extrabold" numberOfLines={1} style={{ color: colors.text }}>{campaign.name}</Text>
            <View className="mt-1 flex-row items-center gap-1">
              <Icon name="megaphone-outline" size={13} color={colors.textSecondary} />
              <Text className="flex-1 text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>{campaign.promotedContent}</Text>
            </View>
          </View>
          <View className="rounded-full px-2.5 py-1" style={{ backgroundColor: `${status.color}20` }}>
            <Text className="text-[10px] font-bold" style={{ color: status.color }}>{status.label}</Text>
          </View>
        </View>

        <View className="mt-4 flex-row justify-between">
          <Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('partner.spent')}</Text>
          <Text className="text-xs font-bold" style={{ color: colors.text }}>{money.format(campaign.amountSpent)} / {money.format(campaign.totalBudget)} FCFA</Text>
        </View>
        <View className="mt-2 h-2 overflow-hidden rounded-full" style={{ backgroundColor: colors.elevated }}>
          <View className="h-full rounded-full bg-[#EF4444]" style={{ width: `${progress}%` }} />
        </View>
        <Text className="mt-1 text-[10px]" style={{ color: colors.textMuted }}>{translate('partner.remaining2')} {money.format(remainingAmount)} FCFA</Text>

        <View className="mt-4 flex-row justify-between">
          <Metric label={translate('partner.impressionCount')} value={performanceAvailable ? money.format(campaign.impressions) : '—'} />
          <Metric label={translate('partner.clicks')} value={performanceAvailable ? money.format(campaign.clicks) : '—'} />
          <Metric label="CTR" value={performanceAvailable ? `${ctr.toFixed(1)} %` : '—'} />
        </View>
        <Text className="mt-4 text-[11px]" style={{ color: colors.textMuted }}>
          {shortDate.format(new Date(campaign.startsAt))} — {shortDate.format(new Date(campaign.endsAt))}
        </Text>
      </View>
    </TouchableOpacity>
  );
}

function Metric({ label, value }: { label: string; value: string }) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <View>
      <Text className="text-[10px]" style={{ color: colors.textMuted }}>{label}</Text>
      <Text className="mt-0.5 text-xs font-bold" style={{ color: colors.text }}>{value}</Text>
    </View>
  );
}
