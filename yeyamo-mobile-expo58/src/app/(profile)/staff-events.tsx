import { useTypedT } from '@/features/language/useT';
import { ActivityIndicator, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useMyStaffEvents } from '@/features/partner-events/useEventStaff';
import { formatDoualaDateTime, formatDoualaTime } from '@/features/partner-shared/douala-time';
import { staffWindowOpensAt, staffWindowState } from '@/features/partner-events/staff-window';
import { getUserMessage } from '@/services/api/errors';
import type { StaffEvent } from '@/features/partner-events/partner-events.types';

/** Un événement se tient aujourd'hui s'il commence ou se termine dans la journée. */
function isToday(event: StaffEvent): boolean {
  const start = event.startAt ? new Date(event.startAt).getTime() : null;
  const end = event.endAt ? new Date(event.endAt).getTime() : null;
  const now = Date.now();
  const dayStart = new Date().setHours(0, 0, 0, 0);
  const dayEnd = dayStart + 24 * 60 * 60 * 1000;
  if (start !== null && start >= dayStart && start < dayEnd) return true;
  return start !== null && end !== null && start <= now && end >= now;
}

/**
 * Ce qu'un membre d'équipe voit : les événements dont il contrôle les billets.
 *
 * <p>Aucune donnée de vente, aucun montant, aucun acheteur — `GET /tickets/staff/me/events`
 * n'en renvoie pas. Un scanneur a besoin de savoir où se présenter, et de scanner.</p>
 */
export default function StaffEventsScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const events = useMyStaffEvents();
  const all = events.data ?? [];
  const today = all.filter(isToday);
  const upcoming = all.filter((event) => !isToday(event));

  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-3 pt-2">
        <TouchableOpacity
          onPress={() => router.back()}
          accessibilityRole="button"
          accessibilityLabel={translate('common.back')}
          className="mr-3 h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
        >
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        <View className="flex-1">
          <Text className="text-lg font-extrabold" style={{ color: colors.text }}>{translate('profile.ticketChecks')}</Text>
          <Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('profile.eventsYouCheckTicketsFor')}</Text>
        </View>
      </View>

      <ScrollView contentContainerStyle={{ padding: 16, paddingBottom: 40 }}>
        {events.isPending ? <ActivityIndicator color={colors.primary} /> : null}
        {events.isError ? (
          <View className="items-center px-4 pt-10">
            <Text className="text-center text-sm" style={{ color: colors.textSecondary }}>
              {getUserMessage(events.error)}
            </Text>
            <View className="mt-4 w-48">
              <Button label={translate('common.retry')} variant="outline" onPress={() => void events.refetch()} />
            </View>
          </View>
        ) : null}
        {!events.isPending && !events.isError && all.length === 0 ? (
          <Text className="text-sm" style={{ color: colors.textSecondary }}>
            {translate('profile.youreNotAssignedToAnyEventsYet')}
          </Text>
        ) : null}

        {today.length > 0 ? (
          <>
            <Text className="mb-2 text-xs font-bold uppercase" style={{ color: colors.textMuted }}>{translate('profile.today')}</Text>
            {today.map((event) => <StaffEventRow key={event.eventId} event={event} />)}
          </>
        ) : null}

        {upcoming.length > 0 ? (
          <>
            <Text className="mb-2 mt-4 text-xs font-bold uppercase" style={{ color: colors.textMuted }}>{translate('profile.upcoming')}</Text>
            {upcoming.map((event) => <StaffEventRow key={event.eventId} event={event} />)}
          </>
        ) : null}
      </ScrollView>
    </SafeScreen>
  );
}

function StaffEventRow({ event }: { event: StaffEvent }) {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const windowState = staffWindowState(event);
  return (
    <View
      className="mb-3 p-4"
      style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
    >
      <Text className="text-base font-bold" style={{ color: colors.text }}>{event.title}</Text>
      <View className="mt-1 flex-row items-center">
        <Icon library="feather" name="calendar" size={13} color={colors.textSecondary} />
        <Text className="ml-2 text-xs" style={{ color: colors.textSecondary }}>
          {formatDoualaDateTime(event.startAt)}
          {event.endAt ? ` → ${formatDoualaTime(event.endAt)}` : ''}
        </Text>
      </View>
      {event.locationName ? (
        <View className="mt-1 flex-row items-center">
          <Icon library="feather" name="map-pin" size={13} color={colors.textSecondary} />
          <Text className="ml-2 flex-1 text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>
            {event.locationName}
          </Text>
        </View>
      ) : null}
      {/*
        T2-C 6.3. La destination a change : `(staff)/scan/{id}` au lieu de
        `(partner-dashboard)/event/{id}/ticket-scans`.

        C'est la cause exacte de C6. Cette LISTE etait deja accessible a un
        explorateur -- elle vit dans `(profile)`, sans garde -- mais son bouton
        menait dans le groupe partenaire, dont le layout rend
        `<PartnerStatusScreen />` des que `canUsePartnerFeatures` est faux. Un
        membre d'equipe explorateur arrivait donc sur la demande de dossier
        partenaire. Le garde est juste ; l'ecran etait dans le mauvais groupe.
      */}
      {windowState === 'open' || windowState === 'unknown' ? (
        <TouchableOpacity
          onPress={() => router.push(
            `/(staff)/scan/${event.eventId}?title=${encodeURIComponent(event.title)}`)}
          accessibilityRole="button"
          className="mt-3 flex-row items-center justify-center gap-2"
          style={{ minHeight: 48, borderRadius: 12, backgroundColor: colors.primary }}
        >
          <Icon library="feather" name="maximize" size={17} color="#FFFFFF" />
          <Text className="text-sm font-bold text-white">{translate('profile.scan')}</Text>
        </TouchableOpacity>
      ) : (
        /*
          T2-C 6.3 : hors periode, on dit QUAND plutot que d'ouvrir une camera qui
          se ferait refuser. Le serveur reste seul juge -- il compare
          `validFrom`/`validUntil` a chaque scan -- mais la personne n'a pas a
          l'apprendre en echouant devant une file d'attente.
        */
        <View
          className="mt-3 flex-row items-center px-4 py-3"
          style={{ minHeight: 48, borderRadius: 12, backgroundColor: colors.elevated }}
        >
          <Icon library="feather" name="clock" size={15} color={colors.textMuted} />
          <Text className="ml-2 flex-1 text-xs" style={{ color: colors.textSecondary }}>
            {windowState === 'before'
              ? translate('profile.checkInWillBeAvailableFromV0', { v0: String(formatDoualaDateTime(staffWindowOpensAt(event))) })
              : translate('profile.ticketChecksHaveEndedForThisEvent')}
          </Text>
        </View>
      )}
    </View>
  );
}
