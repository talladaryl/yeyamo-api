import { Text, TouchableOpacity, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useLanguageStore } from '@/features/language/language.store';
import { APP_LANGUAGES, type AppLanguage } from '@/features/language/language.mapping';

/**
 * Le sélecteur FR | EN des écrans d'avant connexion (T1).
 *
 * <p>Il n'apparaît QUE sur les cinq écrans d'avant connexion : connexion,
 * inscription explorateur, inscription partenaire, mot de passe oublié et
 * saisie du code. Une fois connecté, la langue se change dans
 * Profil &gt; Paramètres &gt; Langue, et ce contrôle n'a plus de raison d'être à
 * l'écran — c'est ce que vérifie `_test_language_selector_on_auth_screens.js`.</p>
 *
 * <p><strong>L'origine du choix compte.</strong> Il enregistre `auth-screen`,
 * et non `settings` : c'est cette origine qui fait gagner le choix sur la langue
 * du profil à la connexion suivante (règle 3). Aucun appel serveur n'est tenté
 * ici — il n'y a pas encore de session.</p>
 *
 * <p><strong>L'icône.</strong> `Icon`, le composant partagé, qui enveloppe
 * Ionicons. `lucide-react-native` n'est pas installé et la consigne interdit
 * toute nouvelle dépendance ; c'est le précédent établi par
 * `VideoPlayBadge.tsx:28-32`.</p>
 */

const LABELS: Record<AppLanguage, string> = { fr: 'FR', en: 'EN' };

/** Le libellé lu à voix haute, toujours dans la langue qu'il désigne. */
const ACCESSIBLE: Record<AppLanguage, string> = {
  fr: 'Langue : français', // i18n-exempt: l'etiquette est dans la langue qu'elle designe, par convention
  en: 'Language: English', // i18n-exempt: idem, l'anglais annonce l'anglais
};

export function LanguageSelector({ testID = 'language-selector' }: { testID?: string }) {
  const colors = useThemeStore((state) => state.colors);
  const language = useLanguageStore((state) => state.language);
  const setLanguage = useLanguageStore((state) => state.setLanguage);

  return (
    <View
      testID={testID}
      accessibilityRole="radiogroup"
      className="flex-row items-center self-end rounded-xl border px-1.5 py-1"
      style={{ backgroundColor: colors.card, borderColor: colors.border }}
    >
      <View className="px-1.5">
        <Icon name="language-outline" size={16} color={colors.textSecondary} />
      </View>
      {APP_LANGUAGES.map((code) => {
        const checked = language === code;
        return (
          <TouchableOpacity
            key={code}
            testID={`${testID}-${code}`}
            onPress={() => { void setLanguage(code, 'auth-screen'); }}
            accessibilityRole="radio"
            /*
             * T1.1 : `checked` ET `selected`. `checked` est ce que la
             * documentation React Native associe au rôle `radio` ; `selected`
             * est ce que la consigne demande, et VoiceOver le lit aussi. Les
             * poser tous deux ne coûte rien et ne laisse aucun lecteur d'écran
             * muet sur l'état du segment.
             */
            accessibilityState={{ checked, selected: checked }}
            accessibilityLabel={ACCESSIBLE[code]}
            hitSlop={{ top: 8, bottom: 8, left: 8, right: 8 }}
            className="items-center justify-center rounded-xl px-3"
            style={{
              minHeight: 44,
              minWidth: 44,
              backgroundColor: checked ? colors.primary : 'transparent',
            }}
          >
            <Text
              className="text-sm font-extrabold"
              style={{ color: checked ? colors.onPrimary : colors.textSecondary }}
            >
              {LABELS[code]}
            </Text>
          </TouchableOpacity>
        );
      })}
    </View>
  );
}
