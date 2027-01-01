import { useTypedT } from '@/features/language/useT';
import { Text, View } from 'react-native';
import { useThemeStore } from '@/features/theme/theme.store';

/**
 * L'étiquette « Partenaire », à côté du pseudo (CP 3.2).
 *
 * <p>Constat de Daryl : après l'approbation, rien sous le nom ne disait que le
 * compte était devenu un compte partenaire.</p>
 *
 * <p>Ce que la ligne sous le nom affiche n'a jamais été un libellé de rôle :
 * c'est le <strong>pseudo</strong> du profil (`@{username}`), généré à
 * l'inscription à partir du nom affiché. Le réécrire en « @partenaire » aurait
 * touché une valeur unique dont dépendent les mentions, la recherche et
 * l'adresse de partage `yeyamo.app/@pseudo`. Décision de Daryl : le pseudo
 * reste, et cette étiquette s'ajoute à côté.</p>
 *
 * <p>Plate, sans dégradé, border-radius 12, aucune icône : elle accompagne le
 * badge rond de {@link CertifiedBadge} sans lui faire concurrence.</p>
 */
export function PartnerRoleTag({ label: labelProp }: { label?: string }) {
  const translate = useTypedT();
  const label = labelProp ?? translate('auth.partner');
  const colors = useThemeStore((state) => state.colors);
  return (
    <View
      className="rounded-xl px-2 py-0.5"
      style={{ backgroundColor: colors.elevated, borderColor: colors.border, borderWidth: 1 }}
      accessibilityRole="text"
      accessibilityLabel={translate('auth.accountTypeScreen.partnerTitle')}
    >
      <Text className="text-xs font-bold" style={{ color: colors.textSecondary }}>{label}</Text>
    </View>
  );
}
