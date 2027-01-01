import { useMemo, useState } from 'react';
import { Text, TextInput, TouchableOpacity, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { YeyamoModal } from '@/components/ui/YeyamoModal';
import { filterByLabel } from '@/features/country/area-search';
import { useThemeStore } from '@/features/theme/theme.store';
import { useTypedT as useT } from '@/features/language/useT';

export type FormSelectOption = { label: string; value: string; description?: string };

/**
 * À partir de combien d'entrées un champ de recherche apparaît (F4.2).
 *
 * <p>En dessous, la liste tient sous les yeux et une barre de recherche ne
 * serait qu'un obstacle de plus à franchir. Au-dessus — les dix régions du
 * Cameroun, ses arrondissements, ses localités — la chercher du doigt est le
 * défaut que F4.2 corrige.</p>
 */
export const SEARCH_THRESHOLD = 8;

/**
 * Le composant de liste, le MÊME partout (F4.2).
 *
 * <p>Le champ de recherche est ajouté ici, et non dans chaque écran : pays,
 * régions, arrondissements, villes, localités, catégories — tous passent par ce
 * composant, donc tous gagnent la recherche d'un coup, et aucun ne peut l'avoir
 * dans une variante différente.</p>
 *
 * <p>Le filtre est insensible aux accents et à la casse : « yaounde » trouve
 * « Yaoundé 1 ». Il vit dans un module pur que le harnais exécute.</p>
 *
 * <p>Le champ est le premier ENFANT de la feuille, et non un en-tête figé : la
 * feuille fait déjà défiler son contenu elle-même et interdit d'y poser un
 * défilement vertical de plus (voir `YeyamoModal`).</p>
 */
export function FormSelect({ label, value, options, placeholder, error, required, onChange }: { label: string; value?: string; options: readonly FormSelectOption[]; placeholder?: string; error?: string; required?: boolean; onChange: (value: string) => void }) {
  const t = useT();
  // Le repli quitte la liste des parametres : « t » n'y existe pas encore.
  const resolvedPlaceholder = placeholder ?? t('ui.select');
  const colors = useThemeStore((state) => state.colors);
  const [open, setOpen] = useState(false);
  const [search, setSearch] = useState('');
  const selected = options.find((option) => option.value === value);
  const searchable = options.length >= SEARCH_THRESHOLD;
  const visible = useMemo(
    () => (searchable ? filterByLabel(options, search) : [...options]),
    [options, search, searchable],
  );
  // La recherche repart vide a chaque ouverture : rouvrir la liste sur un filtre
  // laisse par la fois precedente donne une liste qui parait vide sans raison.
  const close = () => { setOpen(false); setSearch(''); };
  return <View className="mb-4">
    <Text className="mb-2 text-sm font-semibold" style={{ color: colors.textSecondary }}>{label}{required ? <Text style={{ color: colors.primary }}> *</Text> : null}</Text>
    <TouchableOpacity onPress={() => setOpen(true)} className="min-h-12 flex-row items-center rounded-xl border px-4" style={{ backgroundColor: colors.surface, borderColor: error ? colors.primary : colors.border }} accessibilityRole="button" accessibilityLabel={`${label}. ${selected?.label ?? resolvedPlaceholder}`}>
      <Text className="flex-1 text-sm" style={{ color: selected ? colors.text : colors.textMuted }}>{selected?.label ?? resolvedPlaceholder}</Text><Icon name="chevron-down" size={18} color={colors.textMuted} />
    </TouchableOpacity>
    {error ? <Text className="mt-1 text-xs" style={{ color: colors.primary }}>{error}</Text> : null}
    <YeyamoModal visible={open} onClose={close} title={label}>
      {searchable ? <View className="mb-3 min-h-12 flex-row items-center rounded-xl border px-3" style={{ backgroundColor: colors.surface, borderColor: colors.border }}>
        <Icon name="search" size={18} color={colors.textMuted} />
        <TextInput
          value={search}
          onChangeText={setSearch}
          placeholder={t('common.search')}
          placeholderTextColor={colors.textMuted}
          className="ml-2 flex-1 text-sm"
          style={{ color: colors.text }}
          autoCorrect={false}
          autoCapitalize="none"
          returnKeyType="search"
          accessibilityLabel={t('ui.searchIn', { label })}
        />
        {search ? <TouchableOpacity onPress={() => setSearch('')} accessibilityRole="button" accessibilityLabel={t('ui.clearSearch')}><Icon name="close-circle" size={18} color={colors.textMuted} /></TouchableOpacity> : null}
      </View> : null}
      {visible.map((option) => {
          const active = option.value === value;
          return <TouchableOpacity key={option.value} onPress={() => { onChange(option.value); close(); }} className="mb-2 min-h-14 flex-row items-center rounded-2xl border px-4 py-3" style={{ backgroundColor: active ? `${colors.primary}12` : colors.background, borderColor: active ? colors.primary : colors.border }} accessibilityRole="radio" accessibilityState={{ selected: active }}><View className="flex-1"><Text className="font-bold" style={{ color: colors.text }}>{option.label}</Text>{option.description ? <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{option.description}</Text> : null}</View>{active ? <Icon name="checkmark-circle" size={22} color={colors.primary} /> : null}</TouchableOpacity>;
      })}
      {searchable && !visible.length ? <Text className="py-6 text-center text-sm" style={{ color: colors.textSecondary }}>{t('ui.noMatch', { search })}</Text> : null}
    </YeyamoModal>
  </View>;
}
