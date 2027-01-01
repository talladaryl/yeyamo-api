import { useTypedT } from '@/features/language/useT';
import { useMemo, useState } from 'react';
import { ActivityIndicator, Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { SlotForm } from '@/components/partner-offers/SlotForm';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePartnerOffer } from '@/features/partner-offers/usePartnerOffers';
import {
  useCreateRecurrence,
  useCreateSlot,
  useDeleteSlot,
  useOfferSlots,
  useToggleSlot,
} from '@/features/partner-offers/useSlots';
import { formatDoualaDay, formatDoualaTime } from '@/features/partner-shared/douala-time';
import { getUserMessage } from '@/services/api/errors';
import type { OfferSlot, RecurrenceResult } from '@/features/partner-offers/partner-offers.types';

/** Une semaine, en millisecondes : le pas de navigation du calendrier. */
const WEEK_MS = 7 * 86_400_000;

export default function OfferSlotsScreen() {
  const translate = useTypedT();
  const params = useLocalSearchParams<{ id?: string }>();
  const offerId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const offer = usePartnerOffer(offerId);

  // La semaine affichée, à partir d'aujourd'hui.
  const [weekOffset, setWeekOffset] = useState(0);
  const from = useMemo(() => new Date(startOfToday() + weekOffset * WEEK_MS).toISOString(), [weekOffset]);
  const until = useMemo(() => new Date(startOfToday() + (weekOffset + 1) * WEEK_MS).toISOString(), [weekOffset]);

  const slots = useOfferSlots(offerId, from, until);
  const toggle = useToggleSlot(offerId);
  const remove = useDeleteSlot(offerId);
  const addSlot = useCreateSlot(offerId);
  const addRecurrence = useCreateRecurrence(offerId);

  const [adding, setAdding] = useState(false);
  const [result, setResult] = useState<RecurrenceResult | null>(null);
  const [failure, setFailure] = useState<string | null>(null);

  const table = offer.data?.kind === 'TABLE';
  const grouped = useMemo(() => groupByDay(slots.data ?? []), [slots.data]);

  const confirmDelete = (slot: OfferSlot) => {
    Alert.alert(translate('partner.deleteThisTimeSlot'), translate('partner.slotDate', { day: formatDoualaDay(slot.startsAt), time: formatDoualaTime(slot.startsAt) }), [
      { text: translate('common.cancel'), style: 'cancel' },
      {
        text: translate('common.delete'),
        style: 'destructive',
        onPress: async () => {
          setFailure(null);
          try {
            await remove.mutateAsync(slot.id);
          } catch (error) {
            setFailure(getUserMessage(error));
          }
        },
      },
    ]);
  };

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
          <Text className="text-lg font-extrabold" style={{ color: colors.text }}>{translate('partner.timeSlots')}</Text>
          <Text className="text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>
            {offer.data?.title ?? translate('offers.offer')}
          </Text>
        </View>
      </View>

      <View className="flex-row items-center justify-between px-4 pb-3">
        <TouchableOpacity
          onPress={() => setWeekOffset((week) => Math.max(0, week - 1))}
          disabled={weekOffset === 0}
          accessibilityRole="button"
          accessibilityLabel={translate('partner.previousWeek')}
          className="h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated, opacity: weekOffset === 0 ? 0.4 : 1 }}
        >
          <Icon library="feather" name="chevron-left" size={18} color={colors.text} />
        </TouchableOpacity>
        <Text className="text-sm font-semibold" style={{ color: colors.text }}>
          {weekOffset === 0 ? translate('partner.thisWeek') : translate('partner.inV0WeekV1', { v0: String(weekOffset), v1: String(weekOffset === 1 ? '' : 's') })}
        </Text>
        <TouchableOpacity
          onPress={() => setWeekOffset((week) => week + 1)}
          accessibilityRole="button"
          accessibilityLabel={translate('partner.nextWeek')}
          className="h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
        >
          <Icon library="feather" name="chevron-right" size={18} color={colors.text} />
        </TouchableOpacity>
      </View>

      <ScrollView contentContainerStyle={{ padding: 16, paddingBottom: 40 }}>
        {slots.isPending ? <ActivityIndicator color={colors.primary} /> : null}
        {!slots.isPending && grouped.length === 0 ? (
          <Text className="text-sm" style={{ color: colors.textSecondary }}>
            {translate('partner.noSlotsThisWeek')}
          </Text>
        ) : null}

        {grouped.map(([day, daySlots]) => (
          <View key={day} className="mb-4">
            <Text className="mb-2 text-xs font-bold uppercase" style={{ color: colors.textMuted }}>{day}</Text>
            {daySlots.map((slot) => {
              const past = new Date(slot.startsAt).getTime() < Date.now();
              return (
                <View
                  key={slot.id}
                  className="mb-2 p-3.5"
                  style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
                >
                  <View className="flex-row items-center">
                    <Text className="text-sm font-bold" style={{ color: colors.text }}>
                      {formatDoualaTime(slot.startsAt)} → {formatDoualaTime(slot.endsAt)}
                    </Text>
                    <Text className="ml-auto text-xs font-semibold" style={{ color: colors.textSecondary }}>
                      {slot.reserved} / {slot.capacity} {table ? translate('partner.guests') : translate('partner.spots')}
                    </Text>
                  </View>
                  {!slot.open ? (
                    <Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>
                      {translate('partner.closedToNewBookings')}
                    </Text>
                  ) : null}
                  <View className="mt-3 flex-row items-center gap-4">
                    <TouchableOpacity
                      onPress={() => toggle.mutate({ slotId: slot.id, open: !slot.open })}
                      disabled={toggle.isPending || (past && !slot.open)}
                      accessibilityRole="button"
                      style={{ minHeight: 44, justifyContent: 'center', opacity: past && !slot.open ? 0.4 : 1 }}
                    >
                      <Text className="text-sm font-bold" style={{ color: colors.primary }}>
                        {slot.open ? translate('common.close') : translate('partner.reopen')}
                      </Text>
                    </TouchableOpacity>
                    <TouchableOpacity
                      onPress={() => router.push(`/(partner-dashboard)/offers/${offerId}/slots/${slot.id}`)}
                      accessibilityRole="button"
                      style={{ minHeight: 44, justifyContent: 'center' }}
                    >
                      <Text className="text-sm font-bold" style={{ color: colors.primary }}>{translate('events.participants')}</Text>
                    </TouchableOpacity>
                    {/* « Supprimer » n'existe que sans réservation : un créneau vendu
                        ne s'annule que par l'assistance. */}
                    {slot.reserved === 0 ? (
                      <TouchableOpacity
                        onPress={() => confirmDelete(slot)}
                        accessibilityRole="button"
                        style={{ minHeight: 44, justifyContent: 'center' }}
                      >
                        <Text className="text-sm font-bold" style={{ color: colors.danger }}>{translate('common.delete')}</Text>
                      </TouchableOpacity>
                    ) : (
                      <Text className="flex-1 text-xs" style={{ color: colors.textMuted }}>
                        {translate('partner.alreadyBookedCloseThisSlotToStop')}
                      </Text>
                    )}
                  </View>
                </View>
              );
            })}
          </View>
        ))}

        {failure ? (
          <View className="mb-4 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
            <Text className="text-sm" style={{ color: colors.danger }}>{failure}</Text>
          </View>
        ) : null}

        {adding && offer.data ? (
          <View className="mt-2 p-4" style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}>
            <Text className="mb-3 text-sm font-bold" style={{ color: colors.text }}>{translate('partner.addTimeSlots')}</Text>
            <SlotForm
              kind={offer.data.kind}
              isSubmitting={addSlot.isPending || addRecurrence.isPending}
              errorMessage={addSlot.isError ? getUserMessage(addSlot.error)
                : addRecurrence.isError ? getUserMessage(addRecurrence.error) : null}
              result={result}
              onCreateOne={(input) => void addSlot.mutateAsync(input).catch(() => undefined)}
              onCreateRecurrence={(input) => void addRecurrence.mutateAsync(input)
                .then(setResult).catch(() => undefined)}
            />
            <TouchableOpacity
              onPress={() => { setAdding(false); setResult(null); }}
              accessibilityRole="button"
              className="mt-3 items-center justify-center"
              style={{ minHeight: 44 }}
            >
              <Text className="text-sm font-semibold" style={{ color: colors.textSecondary }}>{translate('common.close')}</Text>
            </TouchableOpacity>
          </View>
        ) : (
          <View className="mt-2">
            <Button label={translate('partner.addTimeSlots')} variant="outline" onPress={() => setAdding(true)} />
          </View>
        )}
      </ScrollView>
    </SafeScreen>
  );
}

function startOfToday(): number {
  const now = new Date();
  now.setHours(0, 0, 0, 0);
  return now.getTime();
}

/** Les créneaux groupés par jour, dans l'ordre. */
function groupByDay(slots: readonly OfferSlot[]): [string, OfferSlot[]][] {
  const groups = new Map<string, OfferSlot[]>();
  for (const slot of [...slots].sort((left, right) => left.startsAt.localeCompare(right.startsAt))) {
    const day = formatDoualaDay(slot.startsAt);
    const existing = groups.get(day);
    if (existing) existing.push(slot);
    else groups.set(day, [slot]);
  }
  return [...groups.entries()];
}
