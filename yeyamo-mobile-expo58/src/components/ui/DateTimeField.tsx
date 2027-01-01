import { useState } from 'react';
import { Platform, Text, TouchableOpacity, View } from 'react-native';
import DateTimePicker from '@react-native-community/datetimepicker';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useTypedT as useT, useAppLanguage } from '@/features/language/useT';
import { formatDateLong } from '@/features/language/format';

function parseValue(value: string | undefined, mode: 'date' | 'time') { if (!value) return new Date(); if (mode === 'date') { const parsed = new Date(`${value}T12:00:00`); return Number.isNaN(parsed.getTime()) ? new Date() : parsed; } const [hours, minutes] = value.split(':').map(Number); const date = new Date(); if (Number.isFinite(hours) && Number.isFinite(minutes)) date.setHours(hours, minutes, 0, 0); return date; }
function serialize(date: Date, mode: 'date' | 'time') { if (mode === 'time') return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`; return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`; }

export function DateTimeField({ label, value, onChange, mode = 'date', minimumDate, maximumDate, error, required }: { label: string; value?: string; onChange: (value: string) => void; mode?: 'date' | 'time'; minimumDate?: Date; maximumDate?: Date; error?: string; required?: boolean }) {
  const t = useT();
  const language = useAppLanguage();
  const colors = useThemeStore((state) => state.colors);
  const [visible, setVisible] = useState(false);
  const selectedDate = parseValue(value, mode);
  /*
   * F6.4. `onChange` est DEPRECIE par @react-native-community/datetimepicker 9.2
   * ({@code src/index.d.ts:42}) : « Use onValueChange, onDismiss, and
   * onNeutralButtonPress instead ». Le journal Expo l'annoncait a chaque
   * ouverture d'un selecteur de date, c'est-a-dire a chaque creation d'offre ou
   * d'evenement.
   *
   * La separation est aussi plus claire que l'ancienne : `onChange` encodait le
   * rejet DANS le type d'evenement (`event.type !== 'dismissed'`), ce qu'il
   * fallait penser a tester. Les deux cas ont maintenant chacun leur rappel.
   */
  const handleValueChange = (_event: unknown, date: Date) => {
    // Android ferme le selecteur lui-meme ; iOS le garde ouvert jusqu'a
    // « Termine », pour qu'on puisse corriger son choix.
    if (Platform.OS === 'android') setVisible(false);
    if (date) onChange(serialize(date, mode));
  };
  const handleDismiss = () => setVisible(false);
  /*
   * T2c : la locale etait figee en `'fr-FR'`. Elle passe par le formateur maison,
   * qui rend « 2 janvier 2027 » et « January 2, 2027 » -- un chiffre de jour sans
   * zero initial, ce qui est la forme usuelle dans les deux langues.
   */
  const display = value
    ? mode === 'date' ? formatDateLong(selectedDate, language) : value
    : mode === 'date' ? t('ui.chooseDate') : t('ui.chooseTime');
  return <View className="mb-4"><Text className="mb-2 text-sm font-semibold" style={{ color: colors.textSecondary }}>{label}{required ? <Text style={{ color: colors.primary }}> *</Text> : null}</Text>
    <TouchableOpacity onPress={() => setVisible((current) => !current)} className="min-h-12 flex-row items-center rounded-xl border px-4" style={{ backgroundColor: colors.surface, borderColor: error ? colors.primary : colors.border }} accessibilityRole="button"><Icon name={mode === 'date' ? 'calendar-outline' : 'time-outline'} size={20} color={colors.textSecondary} /><Text className="ml-3 flex-1 text-sm" style={{ color: value ? colors.text : colors.textMuted }}>{display}</Text><Icon name="chevron-down" size={17} color={colors.textMuted} /></TouchableOpacity>
    {visible ? <View className="mt-2 overflow-hidden rounded-2xl border p-2" style={{ backgroundColor: colors.card, borderColor: colors.border }}><DateTimePicker value={selectedDate} mode={mode} display={Platform.OS === 'ios' ? (mode === 'date' ? 'inline' : 'spinner') : 'default'} minimumDate={minimumDate} maximumDate={maximumDate} onValueChange={handleValueChange} onDismiss={handleDismiss} themeVariant={colors.background.startsWith('#0') ? 'dark' : 'light'} />{Platform.OS === 'ios' ? <TouchableOpacity onPress={() => setVisible(false)} className="mt-1 self-end rounded-xl px-4 py-2" style={{ backgroundColor: colors.primary }}><Text className="font-bold text-white">{t('ui.done')}</Text></TouchableOpacity> : null}</View> : null}
    {error ? <Text className="mt-1 text-xs" style={{ color: colors.primary }}>{error}</Text> : null}</View>;
}
