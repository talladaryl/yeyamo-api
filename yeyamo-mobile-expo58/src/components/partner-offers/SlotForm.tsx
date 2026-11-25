import { useMemo, useState } from 'react';
import { Text, TouchableOpacity, View } from 'react-native';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { DateTimeField } from '@/components/ui/DateTimeField';
import { useThemeStore } from '@/features/theme/theme.store';
import { doualaDatePart, doualaToIso } from '@/features/partner-shared/douala-time';
import {
  SERVICE_INTERVALS,
  WEEKDAYS,
  countOccurrences,
  periodWithinLimit,
  serviceStartTimes,
} from '@/features/partner-offers/recurrence';
import { OFFER_LIMITS } from '@/features/partner-offers/partner-offers.types';
import type {
  CreateSlotInput,
  OfferKind,
  RecurrenceInput,
  RecurrenceResult,
  Weekday,
} from '@/features/partner-offers/partner-offers.types';

/**
 * Le formulaire des créneaux : un seul, ou répétés chaque semaine.
 *
 * <p>Pour une **table**, le partenaire pense en service — « de 19 h à 21 h 30, toutes
 * les 30 minutes » — et non en liste d'heures. Le formulaire calcule donc les heures de
 * début lui-même : le serveur n'a aucune notion de service, il ne connaît que des
 * créneaux.</p>
 *
 * <p>Le même formulaire sert l'étape 4 de la création et l'écran « Créneaux ».</p>
 */
export function SlotForm({
  kind,
  isSubmitting,
  errorMessage,
  result,
  onCreateOne,
  onCreateRecurrence,
}: {
  kind: OfferKind;
  isSubmitting: boolean;
  errorMessage?: string | null;
  result?: RecurrenceResult | null;
  onCreateOne: (input: CreateSlotInput) => void;
  onCreateRecurrence: (input: RecurrenceInput) => void;
}) {
  const colors = useThemeStore((state) => state.colors);
  const table = kind === 'TABLE';
  const [mode, setMode] = useState<'one' | 'repeat'>('repeat');

  // Un créneau unique
  const [date, setDate] = useState(doualaDatePart(null));
  const [startTime, setStartTime] = useState('10:00');
  const [endTime, setEndTime] = useState('12:00');
  const [capacity, setCapacity] = useState(table ? '8' : '12');

  // Répétition
  const [weekdays, setWeekdays] = useState<Weekday[]>(['SAT']);
  const [fromDate, setFromDate] = useState(doualaDatePart(null));
  const [untilDate, setUntilDate] = useState(doualaDatePart(
    new Date(Date.now() + 27 * 86_400_000).toISOString()));
  const [duration, setDuration] = useState(table ? String(OFFER_LIMITS.tableSlotDurationDefault) : '120');
  // Activité : des heures de début libres. Table : un service.
  const [activityTimes, setActivityTimes] = useState<string[]>(['10:00']);
  const [newTime, setNewTime] = useState('14:00');
  const [openTime, setOpenTime] = useState('19:00');
  const [closeTime, setCloseTime] = useState('21:30');
  const [interval, setInterval] = useState<number>(30);

  const startTimes = useMemo(
    () => (table ? serviceStartTimes(openTime, closeTime, interval) : activityTimes),
    [table, openTime, closeTime, interval, activityTimes],
  );
  const expected = useMemo(
    () => countOccurrences(weekdays, startTimes, fromDate, untilDate),
    [weekdays, startTimes, fromDate, untilDate],
  );
  const periodOk = periodWithinLimit(fromDate, untilDate);
  const numericCapacity = Number(capacity.replace(/[^0-9]/g, ''));
  const numericDuration = Number(duration.replace(/[^0-9]/g, ''));

  const singleValid = Boolean(doualaToIso(date, startTime) && doualaToIso(date, endTime))
    && doualaToIso(date, endTime)! > doualaToIso(date, startTime)!
    && numericCapacity >= 1;
  const repeatValid = weekdays.length > 0 && startTimes.length > 0 && periodOk
    && expected > 0 && expected <= OFFER_LIMITS.recurrenceMaxSlots
    && numericCapacity >= 1 && numericDuration >= 15;

  const submit = () => {
    if (mode === 'one') {
      const startsAt = doualaToIso(date, startTime);
      const endsAt = doualaToIso(date, endTime);
      if (!startsAt || !endsAt) return;
      onCreateOne({ startsAt, endsAt, capacity: numericCapacity });
      return;
    }
    onCreateRecurrence({
      weekdays,
      startTimes,
      durationMinutes: numericDuration,
      fromDate,
      untilDate,
      capacity: numericCapacity,
    });
  };

  return (
    <View>
      <View className="mb-4 flex-row gap-3">
        <Tile icon="clock" label="Un créneau" selected={mode === 'one'} onPress={() => setMode('one')} />
        <Tile icon="repeat" label="Créneaux répétés" selected={mode === 'repeat'} onPress={() => setMode('repeat')} />
      </View>

      {mode === 'one' ? (
        <View>
          <DateTimeField label="Date" value={date} onChange={setDate} mode="date" required minimumDate={new Date()} />
          <DateTimeField label="Heure de début" value={startTime} onChange={setStartTime} mode="time" required />
          <DateTimeField label="Heure de fin" value={endTime} onChange={setEndTime} mode="time" required />
          <Input
            label={table ? 'Couverts' : 'Places'}
            value={capacity}
            onChangeText={(value) => setCapacity(value.replace(/[^0-9]/g, ''))}
            keyboardType="number-pad"
          />
        </View>
      ) : (
        <View>
          <Text className="mb-2 text-sm font-semibold" style={{ color: colors.text }}>Jours</Text>
          <View className="mb-4 flex-row flex-wrap gap-2">
            {WEEKDAYS.map((day) => {
              const selected = weekdays.includes(day.key);
              return (
                <TouchableOpacity
                  key={day.key}
                  onPress={() => setWeekdays(selected
                    ? weekdays.filter((item) => item !== day.key)
                    : [...weekdays, day.key])}
                  accessibilityRole="checkbox"
                  accessibilityState={{ checked: selected }}
                  className="px-3"
                  style={{
                    minHeight: 44,
                    minWidth: 52,
                    alignItems: 'center',
                    justifyContent: 'center',
                    borderRadius: 12,
                    borderWidth: 1,
                    borderColor: selected ? colors.primary : colors.border,
                    backgroundColor: selected ? colors.accentSoft : colors.card,
                  }}
                >
                  <Text className="text-xs font-bold" style={{ color: selected ? colors.primary : colors.text }}>
                    {day.label}
                  </Text>
                </TouchableOpacity>
              );
            })}
          </View>

          {table ? (
            <View>
              <DateTimeField label="Ouverture du service" value={openTime} onChange={setOpenTime} mode="time" required />
              <DateTimeField label="Fermeture du service" value={closeTime} onChange={setCloseTime} mode="time" required />
              <Text className="mb-2 text-sm font-semibold" style={{ color: colors.text }}>Intervalle</Text>
              <View className="mb-4 flex-row gap-2">
                {SERVICE_INTERVALS.map((value) => {
                  const selected = interval === value;
                  return (
                    <TouchableOpacity
                      key={value}
                      onPress={() => setInterval(value)}
                      accessibilityRole="radio"
                      accessibilityState={{ selected }}
                      className="px-3.5"
                      style={{
                        minHeight: 44,
                        justifyContent: 'center',
                        borderRadius: 12,
                        borderWidth: 1,
                        borderColor: selected ? colors.primary : colors.border,
                        backgroundColor: selected ? colors.accentSoft : colors.card,
                      }}
                    >
                      <Text className="text-xs font-semibold" style={{ color: selected ? colors.primary : colors.text }}>
                        {value} min
                      </Text>
                    </TouchableOpacity>
                  );
                })}
              </View>
              <Input
                label="Durée d’une table (minutes)"
                value={duration}
                onChangeText={(value) => setDuration(value.replace(/[^0-9]/g, ''))}
                keyboardType="number-pad"
                helperText="Le temps qu'une table reste occupée."
              />
              <View className="h-3" />
              <Input
                label="Couverts par créneau"
                value={capacity}
                onChangeText={(value) => setCapacity(value.replace(/[^0-9]/g, ''))}
                keyboardType="number-pad"
              />
              {startTimes.length > 0 ? (
                <Text className="mt-2 text-xs" style={{ color: colors.textSecondary }}>
                  Heures de début : {startTimes.join(', ')}
                </Text>
              ) : (
                <Text className="mt-2 text-xs" style={{ color: colors.danger }}>
                  La fermeture doit suivre l’ouverture.
                </Text>
              )}
            </View>
          ) : (
            <View>
              <Text className="mb-2 text-sm font-semibold" style={{ color: colors.text }}>Heures de début</Text>
              <View className="mb-2 flex-row flex-wrap gap-2">
                {activityTimes.map((time) => (
                  <TouchableOpacity
                    key={time}
                    onPress={() => setActivityTimes(activityTimes.filter((item) => item !== time))}
                    accessibilityRole="button"
                    accessibilityLabel={`Retirer ${time}`}
                    className="flex-row items-center gap-2 px-3"
                    style={{
                      minHeight: 44,
                      justifyContent: 'center',
                      borderRadius: 12,
                      borderWidth: 1,
                      borderColor: colors.primary,
                      backgroundColor: colors.accentSoft,
                    }}
                  >
                    <Text className="text-xs font-bold" style={{ color: colors.primary }}>{time}</Text>
                    <Icon library="feather" name="x" size={13} color={colors.primary} />
                  </TouchableOpacity>
                ))}
              </View>
              <DateTimeField label="Ajouter une heure" value={newTime} onChange={setNewTime} mode="time" />
              <TouchableOpacity
                onPress={() => setActivityTimes(activityTimes.includes(newTime)
                  ? activityTimes
                  : [...activityTimes, newTime].sort())}
                accessibilityRole="button"
                className="mb-4 flex-row items-center justify-center gap-2"
                style={{ minHeight: 44, borderRadius: 12, borderWidth: 1, borderColor: colors.primary }}
              >
                <Icon library="feather" name="plus" size={16} color={colors.primary} />
                <Text className="text-sm font-bold" style={{ color: colors.primary }}>Ajouter cette heure</Text>
              </TouchableOpacity>
              <Input
                label="Durée (minutes)"
                value={duration}
                onChangeText={(value) => setDuration(value.replace(/[^0-9]/g, ''))}
                keyboardType="number-pad"
              />
              <View className="h-3" />
              <Input
                label="Places par créneau"
                value={capacity}
                onChangeText={(value) => setCapacity(value.replace(/[^0-9]/g, ''))}
                keyboardType="number-pad"
              />
            </View>
          )}

          <View className="h-4" />
          <DateTimeField label="À partir du" value={fromDate} onChange={setFromDate} mode="date" required minimumDate={new Date()} />
          <DateTimeField label="Jusqu’au" value={untilDate} onChange={setUntilDate} mode="date" required />
          {!periodOk ? (
            <Text className="mb-2 text-xs" style={{ color: colors.danger }}>
              La répétition ne peut pas dépasser 12 semaines.
            </Text>
          ) : null}

          {/* L'aperçu, avant l'envoi : le partenaire doit savoir ce qu'il crée. */}
          <View className="mt-2 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
            <Text className="text-sm font-bold" style={{ color: colors.text }}>
              {expected > 0 ? `${expected} créneau${expected === 1 ? '' : 'x'} ser${expected === 1 ? 'a' : 'ont'} créé${expected === 1 ? '' : 's'}` : 'Aucun créneau à créer'}
            </Text>
            {expected > OFFER_LIMITS.recurrenceMaxSlots ? (
              <Text className="mt-1 text-xs" style={{ color: colors.danger }}>
                Au maximum {OFFER_LIMITS.recurrenceMaxSlots} créneaux par envoi. Raccourcissez la période ou
                retirez des heures.
              </Text>
            ) : (
              <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
                Les créneaux déjà passés et ceux qui existent déjà seront ignorés.
              </Text>
            )}
          </View>
        </View>
      )}

      {result ? (
        <View className="mt-4 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
          <Text className="text-sm font-bold" style={{ color: colors.text }}>
            {result.created} créneau{result.created === 1 ? '' : 'x'} créé{result.created === 1 ? '' : 's'}
          </Text>
          {result.skipped > 0 ? (
            <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
              {result.skipped} ignoré{result.skipped === 1 ? '' : 's'} : déjà existant ou déjà passé.
            </Text>
          ) : null}
        </View>
      ) : null}

      {errorMessage ? (
        <View className="mt-4 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
          <Text className="text-sm" style={{ color: colors.danger }}>{errorMessage}</Text>
        </View>
      ) : null}

      <View className="mt-5">
        <Button
          label={mode === 'one' ? 'Ajouter ce créneau' : 'Créer les créneaux'}
          disabled={(mode === 'one' ? !singleValid : !repeatValid) || isSubmitting}
          isLoading={isSubmitting}
          onPress={submit}
        />
      </View>
    </View>
  );
}

function Tile({
  icon,
  label,
  selected,
  onPress,
}: {
  icon: string;
  label: string;
  selected: boolean;
  onPress: () => void;
}) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <TouchableOpacity
      onPress={onPress}
      accessibilityRole="radio"
      accessibilityState={{ selected }}
      className="flex-1 items-start p-3.5"
      style={{
        minHeight: 72,
        borderRadius: 12,
        borderWidth: 1,
        borderColor: selected ? colors.primary : colors.border,
        backgroundColor: selected ? colors.accentSoft : colors.card,
      }}
    >
      <Icon library="feather" name={icon} size={19} color={selected ? colors.primary : colors.textSecondary} />
      <Text className="mt-2 text-xs font-bold" style={{ color: selected ? colors.primary : colors.text }}>
        {label}
      </Text>
    </TouchableOpacity>
  );
}
