import { Linking, Text, TouchableOpacity, View } from 'react-native';
import { SupportPageLayout } from '@/components/profile/SupportPageLayout';
import { Icon } from '@/components/ui/Icon';
import { useT } from '@/features/language/useT';
import { useThemeStore } from '@/features/theme/theme.store';
import { TERMS_URL } from '@/config/legal-links';
import {
  TERMS_LAST_UPDATED,
  TERMS_SECTIONS,
  termsAreUnpublished,
} from '@/content/terms-of-service';

/**
 * AP 4.1 — les conditions d'utilisation.
 *
 * <p><strong>Ce qu'il y avait.</strong> L'entrée existait dans Paramètres, et
 * faisait `Alert.alert('CGU', "Conditions d'utilisation")` — une pop-up qui
 * répète son propre titre, sans une ligne de contenu. Un examinateur du Play
 * Store qui tape dessus voit exactement ça, et Google exige des conditions
 * accessibles.</p>
 *
 * <p>Même structure que `privacy-policy.tsx` : le gabarit `SupportPageLayout`, un
 * encart d'avertissement, les sections, puis le lien vers la version canonique du
 * site — celle que le Play Console déclare et que l'éditeur met à jour.</p>
 *
 * <p>Le texte vient de `content/terms-of-service.ts`, pas de l'i18n : un texte
 * juridique se relit en entier et porte une date de version.</p>
 */
export default function TermsOfServiceScreen() {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  const unpublished = termsAreUnpublished();

  return (
    <SupportPageLayout title={t('settings.terms')}>
      {/* Tant que le texte n'est pas rempli, l'écran le dit. Il ne fait jamais
          passer une section vide pour une section lue. */}
      {unpublished ? (
        <View
          className="mb-5 rounded-2xl border p-4"
          style={{ backgroundColor: `${colors.primary}10`, borderColor: `${colors.primary}35` }}
        >
          <Text className="text-sm leading-6" style={{ color: colors.text }}>
            Les conditions d’utilisation de YeYamo sont en cours de publication. La version en
            vigueur est consultable sur notre site, dont le lien figure au bas de cette page.
          </Text>
        </View>
      ) : null}

      {TERMS_LAST_UPDATED.trim() !== '' ? (
        <Text className="mb-5 text-xs" style={{ color: colors.textMuted }}>
          Dernière mise à jour : {TERMS_LAST_UPDATED}
        </Text>
      ) : null}

      {TERMS_SECTIONS.map((section) => (
        <View key={section.id} className="mb-5">
          <Text className="mb-2 text-base font-extrabold" style={{ color: colors.text }}>
            {section.title}
          </Text>
          {section.body.trim() !== '' ? (
            <Text className="text-sm leading-6" style={{ color: colors.textSecondary }}>
              {section.body}
            </Text>
          ) : (
            <Text className="text-sm leading-6 italic" style={{ color: colors.textMuted }}>
              Cette section est en cours de publication.
            </Text>
          )}
        </View>
      ))}

      {/* Le même pied que la politique de confidentialité : l'écran embarqué est
          lisible hors connexion, mais c'est la page web qui fait foi. */}
      <View
        className="mb-5 rounded-2xl border p-4"
        style={{ backgroundColor: colors.card, borderColor: colors.border }}
      >
        <Text className="text-sm leading-6" style={{ color: colors.textSecondary }}>
          La version complète et à jour est publiée sur notre site.
        </Text>
        <TouchableOpacity
          onPress={() => void Linking.openURL(TERMS_URL)}
          className="mt-3 min-h-12 flex-row items-center"
          accessibilityRole="link"
          accessibilityLabel="Ouvrir les conditions d’utilisation sur yeyamo.com"
        >
          <Icon name="document-text-outline" size={19} color={colors.primary} />
          <Text className="ml-2 flex-1 text-sm font-bold" style={{ color: colors.primary }}>
            Conditions d’utilisation sur yeyamo.com
          </Text>
        </TouchableOpacity>
      </View>
    </SupportPageLayout>
  );
}
