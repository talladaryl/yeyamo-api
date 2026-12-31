import { Linking, Text, TouchableOpacity, View } from 'react-native';
import { SupportPageLayout } from '@/components/profile/SupportPageLayout';
import { Icon } from '@/components/ui/Icon';
import { useT } from '@/features/language/useT';
import { useThemeStore } from '@/features/theme/theme.store';
import { ACCOUNT_DELETION_URL, PRIVACY_POLICY_URL } from '@/config/legal-links';

const SECTION_KEYS = ['collected', 'use', 'location', 'content', 'security', 'choices', 'contact'] as const;

export default function PrivacyPolicyScreen() {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  return (
    <SupportPageLayout title={t('support.privacyPolicyTitle')}>
      <View className="mb-5 rounded-2xl border p-4" style={{ backgroundColor: `${colors.primary}10`, borderColor: `${colors.primary}35` }}>
        <Text className="text-sm leading-6" style={{ color: colors.text }}>{t('support.privacyNotice')}</Text>
      </View>
      {SECTION_KEYS.map((key) => (
        <View key={key} className="mb-5">
          <Text className="mb-2 text-base font-extrabold" style={{ color: colors.text }}>{t(`support.privacySections.${key}.title`)}</Text>
          <Text className="text-sm leading-6" style={{ color: colors.textSecondary }}>{t(`support.privacySections.${key}.body`)}</Text>
        </View>
      ))}

      {/* R2 lot C. Cet ecran est lisible hors connexion, ce qui est utile, mais Google
          Play exige une politique accessible par URL -- et la page web porte le texte
          complet, celui que l'editeur met a jour. Le lien mene donc a la version
          canonique, sans retirer la version embarquee. */}
      <View className="mb-5 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
        <Text className="text-sm leading-6" style={{ color: colors.textSecondary }}>
          La version complete et a jour est publiee sur notre site.
        </Text>
        <TouchableOpacity
          onPress={() => void Linking.openURL(PRIVACY_POLICY_URL)}
          className="mt-3 min-h-12 flex-row items-center"
          accessibilityRole="link"
          accessibilityLabel="Ouvrir la politique de confidentialite sur yeyamo.com"
        >
          <Icon name="document-text-outline" size={19} color={colors.primary} />
          <Text className="ml-2 flex-1 text-sm font-bold" style={{ color: colors.primary }}>
            Politique de confidentialite sur yeyamo.com
          </Text>
        </TouchableOpacity>
        <TouchableOpacity
          onPress={() => void Linking.openURL(ACCOUNT_DELETION_URL)}
          className="min-h-12 flex-row items-center border-t"
          style={{ borderColor: colors.border }}
          accessibilityRole="link"
          accessibilityLabel="Ouvrir la page de suppression de compte sur yeyamo.com"
        >
          <Icon name="trash-outline" size={19} color={colors.primary} />
          <Text className="ml-2 flex-1 text-sm font-bold" style={{ color: colors.primary }}>
            Comment supprimer mon compte
          </Text>
        </TouchableOpacity>
      </View>
    </SupportPageLayout>
  );
}
