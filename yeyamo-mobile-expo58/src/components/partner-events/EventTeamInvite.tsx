import { useTypedT } from '@/features/language/useT';
import { useMemo, useState } from 'react';
import { ActivityIndicator, Text, TouchableOpacity, View } from 'react-native';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useEventStaff, useInviteToEventTeam, useRemoveStaff } from '@/features/partner-events/useEventStaff';
import {
  readTeamInvite,
  teamInviteHint,
  teamInviteSentMessage,
  TEAM_INVITE_HELPER,
} from '@/features/partner-events/team-invite';
import { getUserMessage } from '@/services/api/errors';
import type { StaffMember } from '@/features/partner-events/partner-events.types';

/**
 * L'équipe de contrôle d'un événement : la même sur les deux écrans (H2 1.4).
 *
 * <p><strong>Pourquoi un composant partagé.</strong> L'étape « Équipe » du
 * parcours de création et le tableau de bord de l'événement font exactement la
 * même chose. Les laisser diverger ferait que l'organisateur ne retrouverait pas,
 * après la création, l'écran qu'il vient d'utiliser pendant celle-ci.</p>
 *
 * <p><strong>Une invitation ne bloque jamais rien.</strong> `onFailure` n'est pas
 * fourni par le parcours de création : un échec reste affiché ici, dans la carte,
 * et l'étape suivante demeure accessible. Un événement ne doit pas être perdu
 * parce qu'une invitation n'est pas partie.</p>
 */
export function EventTeamInvite({ eventId, compact = false }: { eventId: string; compact?: boolean }) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const staff = useEventStaff(eventId);
  const invite = useInviteToEventTeam(eventId);
  const remove = useRemoveStaff(eventId);

  const [entry, setEntry] = useState('');
  const [failure, setFailure] = useState<string | null>(null);
  const [sent, setSent] = useState<string | null>(null);

  const target = useMemo(() => readTeamInvite(entry), [entry]);
  const hint = teamInviteHint(target);
  const members = (staff.data ?? []).filter((member) => member.status === 'ACTIVE');

  const submit = async () => {
    if (!target.submittable) return;
    setFailure(null);
    setSent(null);
    try {
      await invite.mutateAsync(target);
      setEntry('');
      setSent(teamInviteSentMessage(target.kind));
    } catch (error) {
      /*
       * L'échec reste ICI. L'appelant n'est pas prévenu : dans le parcours de
       * création, une invitation refusée ne doit ni annuler l'événement, ni
       * empêcher de passer à l'étape suivante.
       */
      setFailure(getUserMessage(error));
    }
  };

  return (
    <View>
      {compact ? null : (
        <View className="mb-4 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
          <Text className="text-xs leading-5" style={{ color: colors.text }}>
            {translate('partnerEvents.teamMembersCanOnlyScanTicketsFor')}
          </Text>
        </View>
      )}

      {staff.isPending ? <ActivityIndicator color={colors.primary} /> : null}

      {members.map((member) => (
        <View
          key={member.assignmentId}
          className="mb-3 flex-row items-center p-3.5"
          style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
        >
          <View className="h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.accentSoft }}>
            <Icon library="feather" name="user" size={17} color={colors.primary} />
          </View>
          <View className="ml-3 flex-1">
            <Text className="text-sm font-bold" style={{ color: colors.text }}>{member.displayName}</Text>
            <Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('profile.ticketChecks')}</Text>
          </View>
          <TouchableOpacity
            onPress={() => void removeMember(member)}
            accessibilityRole="button"
            accessibilityLabel={translate('partnerEvents.removeV0', { v0: String(member.displayName) })}
            style={{ minHeight: 44, justifyContent: 'center', paddingHorizontal: 8 }}
          >
            <Text className="text-sm font-bold" style={{ color: colors.danger }}>{translate('places.remove')}</Text>
          </TouchableOpacity>
        </View>
      ))}

      <View className="mt-1 p-4" style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}>
        <Input
          label={translate('partnerEvents.usernameOrEmailAddress')}
          value={entry}
          onChangeText={(value) => { setEntry(value); setSent(null); setFailure(null); }}
          keyboardType={target.kind === 'EMAIL' ? 'email-address' : 'default'}
          autoCapitalize="none"
          autoCorrect={false}
          placeholder={translate('partnerEvents.officialChecker')}
          helperText={hint ?? TEAM_INVITE_HELPER}
        />
        {failure ? <Text className="mt-2 text-sm" style={{ color: colors.danger }}>{failure}</Text> : null}
        {sent ? <Text className="mt-2 text-sm leading-5" style={{ color: colors.textSecondary }}>{sent}</Text> : null}
        <View className="mt-4">
          <Button
            label={translate('partnerEvents.inviteThisPerson')}
            disabled={!target.submittable || invite.isPending}
            isLoading={invite.isPending}
            onPress={() => void submit()}
          />
        </View>
      </View>
    </View>
  );

  async function removeMember(member: StaffMember) {
    setFailure(null);
    try {
      await remove.mutateAsync(member.assignmentId);
    } catch (error) {
      setFailure(getUserMessage(error));
    }
  }
}
