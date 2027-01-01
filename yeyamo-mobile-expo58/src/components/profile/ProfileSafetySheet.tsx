import { useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { Alert, Text, TouchableOpacity, View } from 'react-native';
import { Button } from '@/components/ui/Button';
import { FormSelect } from '@/components/ui/FormSelect';
import { Input } from '@/components/ui/Input';
import { YeyamoModal } from '@/components/ui/YeyamoModal';
import { Icon } from '@/components/ui/Icon';
import { useCreateModerationReport } from '@/features/interactions/moderation.hooks';
import type { ReportReason } from '@/features/interactions/moderation.api';
import { useBlockedUsers, useMutedUsers, useSocialSafetyActions } from '@/features/social/useSocial';
import { useThemeStore } from '@/features/theme/theme.store';

function getReportReasons(translate: ReturnType<typeof useTypedT>): { value: ReportReason; label: string }[] {
  return [
  { value: 'SPAM', label: translate('profile.spamOrUnwantedAdvertising') },
  { value: 'HARASSMENT', label: translate('feed.harassment') },
  { value: 'HATE_SPEECH', label: translate('feed.hateSpeech') },
  { value: 'VIOLENCE', label: translate('profile.violenceOrThreats') },
  { value: 'FRAUD', label: translate('profile.fraudOrScam') },
  { value: 'MISINFORMATION', label: translate('profile.misinformation') },
  { value: 'PERSONAL_DATA', label: translate('profile.personalData') },
  { value: 'OTHER', label: translate('feed.otherReason') },
];
}

export function ProfileSafetySheet({ visible, onClose, profileId, displayName }: { visible: boolean; onClose: () => void; profileId: string; displayName: string }) {
  const translate = useTypedT();
  const REPORT_REASONS = getReportReasons(translate);
  const mutedUsers = useMutedUsers();
  const blockedUsers = useBlockedUsers();
  const safety = useSocialSafetyActions();
  const report = useCreateModerationReport();
  const [reporting, setReporting] = useState(false);
  const [reason, setReason] = useState<ReportReason>();
  const [details, setDetails] = useState('');
  const muted = mutedUsers.data?.some((user) => String(user.id) === profileId) ?? false;
  const blocked = blockedUsers.data?.some((user) => String(user.id) === profileId) ?? false;
  const pending = safety.mute.isPending || safety.unmute.isPending || safety.block.isPending || safety.unblock.isPending;

  const runSafetyAction = async (kind: 'mute' | 'unmute' | 'block' | 'unblock') => {
    try {
      await safety[kind].mutateAsync(profileId);
      onClose();
    } catch {
      Alert.alert(translate('adventure.actionFailedTitle'), translate('profile.couldntSaveThisChangeTryAgain'));
    }
  };

  const submitReport = async () => {
    if (!reason || report.isPending) return;
    try {
      await report.mutateAsync({ targetType: 'USER', targetId: profileId, reason, ...(details.trim() ? { details: details.trim() } : {}) });
      setReason(undefined); setDetails(''); setReporting(false); onClose();
      Alert.alert(translate('places.reportSent'), translate('profile.thanksYourReportWasSentToThe'));
    } catch {
      Alert.alert(translate('places.reportFailed'), translate('profile.couldntSendTheReportTryAgain'));
    }
  };

  return <YeyamoModal visible={visible} onClose={() => { setReporting(false); onClose(); }} title={reporting ? translate('profile.reportProfile') : translate('profile.optionsForV0', { v0: String(displayName) })}>
    {reporting ? <View><FormSelect label={translate('partner.reason')} value={reason} options={REPORT_REASONS} placeholder={translate('profile.chooseAReason')} onChange={(value) => setReason(value as ReportReason)} required /><Input label={translate('profile.detailsOptional')} value={details} onChangeText={setDetails} placeholder={translate('profile.addUsefulContext')} multiline containerClassName="mt-3" /><View className="mt-4 flex-row gap-3"><View className="flex-1"><Button label={translate('common.back')} variant="secondary" onPress={() => setReporting(false)} /></View><View className="flex-1"><Button label={translate('chat.send')} onPress={() => void submitReport()} disabled={!reason || report.isPending} isLoading={report.isPending} /></View></View></View> : <View className="gap-2"><SheetAction iconLibrary="feather" icon={muted ? 'eye' : 'eye-off'} label={muted ? translate('profile.unmuteProfile') : translate('profile.muteProfile')} description={muted ? translate('profile.theirContentMayAppearInYourFeed') : translate('profile.quietlyHideTheirContentFromYourPersonalized')} disabled={pending} onPress={() => void runSafetyAction(muted ? 'unmute' : 'mute')} /><SheetAction icon={blocked ? 'lock-open-outline' : 'ban-outline'} label={blocked ? translate('profile.unblockProfile') : translate('profile.blockProfile')} description={blocked ? translate('profile.allowInteractionsAgain') : translate('profile.thisAlsoRemovesBothFollows')} disabled={pending} onPress={() => void runSafetyAction(blocked ? 'unblock' : 'block')} /><SheetAction icon="flag-outline" label={translate('profile.reportProfile')} description={translate('profile.chooseAReasonForTheModerators')} disabled={pending} onPress={() => setReporting(true)} danger /></View>}
  </YeyamoModal>;
}

function SheetAction({ icon, iconLibrary, label, description, onPress, disabled, danger = false }: { icon: string; iconLibrary?: 'feather'; label: string; description: string; onPress: () => void; disabled: boolean; danger?: boolean }) {
  const colors = useThemeStore((state) => state.colors);
  return <TouchableOpacity onPress={onPress} disabled={disabled} className="min-h-16 flex-row items-center rounded-2xl border p-3" style={{ backgroundColor: colors.surface, borderColor: colors.border, opacity: disabled ? 0.55 : 1 }} accessibilityRole="button" accessibilityLabel={label}><View className="h-10 w-10 items-center justify-center rounded-xl" style={{ backgroundColor: danger ? `${colors.primary}18` : colors.elevated }}><Icon library={iconLibrary} name={icon} size={20} color={danger ? colors.primary : colors.text} /></View><View className="ml-3 flex-1"><Text className="font-bold" style={{ color: danger ? colors.primary : colors.text }}>{label}</Text><Text className="mt-0.5 text-xs leading-4" style={{ color: colors.textSecondary }}>{description}</Text></View></TouchableOpacity>;
}
