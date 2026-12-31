import { ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useRouter } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import { useThemeStore } from '@/features/theme/theme.store';
import { useLanguageStore } from '@/features/language/language.store';
import { useT } from '@/features/language/useT';
import type { AppLanguage } from '@/features/language/language.mapping';

/**
 * Profil &gt; Paramètres &gt; Langue (T1).
 *
 * <p><strong>Ce que faisait cet écran.</strong> Un `useState` local nourri par
 * `getCurrentLanguage()`, et un `saveLanguage` qui n'affectait qu'une variable
 * de module : rien n'était persisté, rien ne se re-rendait ailleurs, et le
 * profil serveur n'était jamais mis à jour. Les quatre textes étaient en dur,
 * donc l'écran de la langue était lui-même le seul à ne jamais changer de
 * langue.</p>
 *
 * <p>Il lit maintenant le store, et l'origine enregistrée est `settings` : le
 * choix est persisté ET poussé vers `PATCH /users/me/language`. Si cet appel
 * échoue, la langue reste appliquée et la reprise est annoncée à l'écran —
 * règle 5 de la consigne.</p>
 */
export default function LanguageScreen() {
  const router = useRouter();
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  const language = useLanguageStore((state) => state.language);
  const setLanguage = useLanguageStore((state) => state.setLanguage);
  const pendingProfileSync = useLanguageStore((state) => state.pendingProfileSync);

  const chooseLanguage = (next: AppLanguage) => {
    void setLanguage(next, 'settings');
  };

  return <SafeAreaView className="flex-1" edges={['top']} style={{ backgroundColor: colors.background }}>
    <View className="border-b px-4 py-3" style={{ borderColor: colors.border }}>
      <View className="flex-row items-center">
        <TouchableOpacity onPress={() => router.back()} className="-ml-2 p-2" accessibilityRole="button" accessibilityLabel={t('common.back')}>
          <Ionicons name="chevron-back" size={24} color={colors.text} />
        </TouchableOpacity>
        <Text className="ml-2 text-xl font-bold" style={{ color: colors.text }}>{t('settings.language')}</Text>
      </View>
    </View>
    <ScrollView contentContainerStyle={{ padding: 20, paddingBottom: 32 }}>
      <Text className="text-2xl font-extrabold" style={{ color: colors.text }}>{t('settings.languageScreen.title')}</Text>
      <Text className="mt-2 text-sm leading-5" style={{ color: colors.textSecondary }}>{t('settings.languageScreen.subtitle')}</Text>
      <View className="mt-8 gap-3">
        <LanguageChoice
          code="fr"
          title={t('settings.languageScreen.frenchTitle')}
          description={t('settings.languageScreen.frenchDescription')}
          selected={language === 'fr'}
          onPress={() => chooseLanguage('fr')}
        />
        <LanguageChoice
          code="en"
          title={t('settings.languageScreen.englishTitle')}
          description={t('settings.languageScreen.englishDescription')}
          selected={language === 'en'}
          onPress={() => chooseLanguage('en')}
        />
      </View>
      {pendingProfileSync ? (
        <Text className="mt-4 text-xs leading-5" style={{ color: colors.textMuted }}>
          {t('settings.languageScreen.syncDeferred')}
        </Text>
      ) : null}
    </ScrollView>
  </SafeAreaView>;
}

function LanguageChoice({ code, title, description, selected, onPress }: { code: AppLanguage; title: string; description: string; selected: boolean; onPress: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return <TouchableOpacity
    onPress={onPress}
    className="flex-row items-center rounded-xl border p-4"
    style={{ minHeight: 44, backgroundColor: selected ? colors.primary : colors.card, borderColor: selected ? colors.primary : colors.border }}
    accessibilityRole="radio"
    accessibilityState={{ selected }}
    accessibilityLabel={`${title} : ${description}`}
  >
    <View className="h-11 w-11 items-center justify-center rounded-xl" style={{ backgroundColor: selected ? 'rgba(255,255,255,0.2)' : colors.elevated }}>
      <Text className="font-extrabold" style={{ color: selected ? colors.onPrimary : colors.text }}>{code.toUpperCase()}</Text>
    </View>
    <View className="ml-3 flex-1">
      <Text className="font-semibold" style={{ color: selected ? colors.onPrimary : colors.text }}>{title}</Text>
      <Text className="mt-0.5 text-xs" style={{ color: selected ? '#FEE2E2' : colors.textSecondary }}>{description}</Text>
    </View>
    {selected ? <Ionicons name="checkmark-circle" size={22} color={colors.onPrimary} /> : null}
  </TouchableOpacity>;
}
