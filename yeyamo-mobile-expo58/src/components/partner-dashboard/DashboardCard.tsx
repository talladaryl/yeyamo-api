import { useTypedT } from '@/features/language/useT';
import { ActivityIndicator, Text, TouchableOpacity, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';

/**
 * Une carte du tableau de bord partenaire (CP 7.1).
 *
 * <p>Chaque indicateur porte son PROPRE état. C'est la règle de la consigne, et
 * elle compte : les indicateurs viennent de services différents — analytics,
 * place, event, offer, user — et une seule panne ne doit pas vider l'écran. Une
 * carte en erreur dit « Impossible de charger cette donnée » et propose
 * « Réessayer », les autres continuent d'afficher la leur.</p>
 *
 * <p>Plate, sans dégradé, border-radius 12, icône Feather. Le rouge de marque
 * reste au destructif : la carte est posée sur la surface du thème.</p>
 */
export type DashboardCardProps = {
  label: string;
  /** Déjà formaté — `formatCount`, `formatRating`, `formatAmount`. */
  value: string;
  /** Précision sous la valeur : période, statut, unité. */
  hint?: string | null;
  icon?: string;
  isLoading?: boolean;
  isError?: boolean;
  onRetry?: () => void;
};

export function DashboardCard({
  label,
  value,
  hint,
  icon = 'bar-chart-2',
  isLoading = false,
  isError = false,
  onRetry,
}: DashboardCardProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);

  return (
    <View
      className="flex-1 p-4"
      style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
      accessibilityLabel={isError ? translate('partner.v0DataUnavailable', { v0: String(label) }) : `${label} : ${value}`}
    >
      <View className="flex-row items-center gap-2">
        <Icon library="feather" name={icon} size={15} color={colors.textSecondary} />
        <Text className="flex-1 text-xs font-semibold" style={{ color: colors.textSecondary }} numberOfLines={2}>
          {label}
        </Text>
      </View>

      {isError ? (
        <View className="mt-2">
          <Text className="text-xs leading-5" style={{ color: colors.textSecondary }}>
            {translate('partner.couldntLoadThisInformation')}
          </Text>
          {onRetry ? (
            <TouchableOpacity
              onPress={onRetry}
              className="mt-2 self-start px-3 py-1.5"
              style={{ borderRadius: 12, backgroundColor: colors.primary }}
              accessibilityRole="button"
              accessibilityLabel={translate('partner.retryV0', { v0: String(label) })}
            >
              <Text className="text-xs font-bold text-white">{translate('common.retry')}</Text>
            </TouchableOpacity>
          ) : null}
        </View>
      ) : isLoading ? (
        <View className="mt-3 self-start"><ActivityIndicator color={colors.primary} /></View>
      ) : (
        <>
          <Text className="mt-2 text-2xl font-extrabold" style={{ color: colors.text }}>{value}</Text>
          {hint ? <Text className="mt-0.5 text-xs" style={{ color: colors.textMuted }}>{hint}</Text> : null}
        </>
      )}
    </View>
  );
}
