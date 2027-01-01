import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { useRef } from 'react';
import { Alert, FlatList, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Avatar } from '@/components/ui/Avatar';
import { Icon } from '@/components/ui/Icon';
import { StaffInviteSheet, type StaffInviteSheetHandle } from '@/components/partner-dashboard/staff/StaffInviteSheet';
import { useEventStaff, useRevokeEventStaff, useUpdateEventStaffRole } from '@/features/partner-staff/usePartnerStaff';
import { useEventTicketing } from '@/features/ticketing/useTicketing';
import { useThemeStore } from '@/features/theme/theme.store';
import type { EventStaffAssignment, StaffRole } from '@/features/partner-staff/types';

function getRole(translate: ReturnType<typeof useTypedT>): Record<StaffRole, string> {
  return { EVENT_MANAGER: translate('partner.manager'), ACCESS_CONTROLLER: translate('partner.ticketChecker'), CASHIER: translate('partner.cashier'), SUPERVISOR: translate('partner.supervisor') };
}

export default function EventStaffScreen() {
  const translate = useTypedT();
  const ROLE = getRole(translate);
  const { id = '' } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const sheet = useRef<StaffInviteSheetHandle>(null);
  const event = useEventTicketing(id);
  const staff = useEventStaff(id);
  const updateRole = useUpdateEventStaffRole(id);
  const revoke = useRevokeEventStaff(id);
  const active = staff.data?.filter((member) => member.status === 'ACTIVE') ?? [];
  const confirmRevoke = (member: EventStaffAssignment) => Alert.alert(translate('partner.revokeThisMembersAccess'), translate('partner.v0WillImmediatelyLoseAccessToThis', { v0: String(member.displayName) }), [
    { text: translate('common.cancel'), style: 'cancel' },
    { text: translate('partner.revoke'), style: 'destructive', onPress: () => revoke.mutate(member.id) },
  ]);
  const actions = (member: EventStaffAssignment) => Alert.alert(member.displayName, undefined, [
    { text: translate('partner.editRole'), onPress: () => Alert.alert(translate('partner.chooseRole'), undefined, (Object.keys(ROLE) as StaffRole[]).map((role) => ({ text: ROLE[role], onPress: () => updateRole.mutate({ assignmentId: member.id, role }) }))) },
    { text: translate('partner.revoke'), style: 'destructive', onPress: () => confirmRevoke(member) },
    { text: translate('common.cancel'), style: 'cancel' },
  ]);
  return <SafeScreen>
    <View className="flex-row items-center px-4 pb-3 pt-2"><TouchableOpacity onPress={() => router.back()} className="mr-3 h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}><Icon name="arrow-back" size={22} color={colors.text} /></TouchableOpacity><View className="flex-1"><Text className="text-xl font-extrabold" style={{ color: colors.text }}>{translate('partner.eventTeam')}</Text><Text className="text-xs" style={{ color: colors.textSecondary }}>{event.data?.eventName ?? translate('create.event')}</Text></View></View>
    <FlatList data={staff.data ?? []} keyExtractor={(item) => item.id} renderItem={({ item }) => <StaffRow member={item} onActions={() => actions(item)} />} contentContainerStyle={{ paddingHorizontal: 16, paddingBottom: 30 }} refreshing={staff.isRefetching} onRefresh={staff.refetch} ListHeaderComponent={<><View className="my-3 flex-row gap-3"><Summary label={translate('partner.activeItems')} value={active.length} /><Summary label={translate('partner.ticketCheckers')} value={active.filter((item) => item.role === 'ACCESS_CONTROLLER').length} /><Summary label={translate('partner.teamManagers')} value={active.filter((item) => item.role === 'EVENT_MANAGER').length} /></View><TouchableOpacity onPress={() => sheet.current?.open()} className="mb-5 flex-row items-center justify-center gap-2 rounded-xl bg-[#EF4444] py-3.5"><Icon name="person-add-outline" size={20} color="#FFFFFF" /><Text className="font-bold text-white">{translate('partner.inviteMember')}</Text></TouchableOpacity></>} />
    <StaffInviteSheet ref={sheet} eventId={id} />
  </SafeScreen>;
}

function Summary({ label, value }: { label: string; value: number }) { return <View className="flex-1 rounded-xl bg-[#EF4444] p-3"><Text className="text-xl font-extrabold text-white">{value}</Text><Text className="text-[10px] text-white/75">{label}</Text></View>; }
function StaffRow({ member, onActions }: { member: EventStaffAssignment; onActions: () => void }) {
  const translate = useTypedT();
  const ROLE = getRole(translate); const colors = useThemeStore((state) => state.colors); const labels: Record<string, string> = { PENDING: translate('profile.pending'), ACTIVE: translate('partner.active'), REVOKED: translate('profile.revoked'), EXPIRED: translate('profile.expired') }; const active = member.status === 'ACTIVE'; return <View className="mb-3 flex-row items-center rounded-2xl border p-3" style={{ backgroundColor: colors.card, borderColor: colors.border }}><Avatar uri={member.avatarUrl} displayName={member.displayName} size={46} /><View className="ml-3 min-w-0 flex-1"><View className="flex-row items-center gap-2"><Text className="flex-1 font-bold" numberOfLines={1} style={{ color: colors.text }}>{member.displayName}</Text><Text className="text-[10px] font-semibold" style={{ color: active ? '#22C55E' : colors.textMuted }}>{labels[member.status] ?? member.status}</Text></View><Text className="mt-0.5 text-xs text-[#EF4444]">{ROLE[member.role]}</Text><Text className="mt-1 text-[10px]" style={{ color: colors.textSecondary }}>{translate('partner.from')} {localized.formatDate(new Date(member.validFrom))} {translate('partner.to')} {localized.formatDate(new Date(member.validUntil))}</Text></View><TouchableOpacity onPress={onActions} className="h-10 w-10 items-center justify-center"><Icon name="ellipsis-vertical" size={19} color={colors.textSecondary} /></TouchableOpacity></View>; }
