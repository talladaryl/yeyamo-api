import { ActivityIndicator, Text, TouchableOpacity, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';

type ListStateMessageProps = {
  /** Vrai pendant le premier chargement de la liste. */
  isLoading?: boolean;
  /** Vrai quand la requete a echoue : on ne dit PAS « aucun contenu ». */
  isError: boolean;
  /** Relance la requete ; sans elle, aucun bouton « Reessayer » n'est propose. */
  onRetry?: () => void;
  /** Ce qu'on lit quand le serveur a repondu et que la liste est vide. */
  emptyLabel: string;
  /** Ce qu'on lit quand le serveur n'a pas repondu. */
  errorLabel: string;
  /** Icone Ionicons de l'etat vide. */
  icon?: string;
};

/**
 * L'etat d'une liste d'exploration : chargement, echec, ou liste vide (T2-B 4.2).
 *
 * <p><strong>Le defaut corrige.</strong> Les ecrans d'exploration n'avaient
 * qu'un seul message, celui de la liste vide — « Aucune experience publiee. » —
 * affiche AUSSI quand la requete echouait, puisqu'une requete en erreur rend
 * `data` indefini et donc une liste vide. La personne lisait donc « il n'y a
 * rien » la ou il fallait lire « ca n'a pas pu etre charge », sans aucun moyen
 * de reessayer. Les deux raisons sont desormais distinctes, et l'echec propose
 * de relancer.</p>
 */
export function ListStateMessage({ isLoading = false, isError, onRetry, emptyLabel, errorLabel, icon = 'compass-outline' }: ListStateMessageProps) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);

  if (isLoading) {
    return <View className="items-center py-16"><ActivityIndicator color={colors.primary} /></View>;
  }

  return (
    <View className="items-center px-8 py-16">
      <Icon library="ionicons" name={isError ? 'cloud-offline-outline' : icon} size={36} color={colors.textMuted} />
      <Text className="mt-3 text-center text-sm" style={{ color: colors.textSecondary }}>
        {isError ? errorLabel : emptyLabel}
      </Text>
      {isError && onRetry ? (
        <TouchableOpacity onPress={onRetry} className="mt-4 h-11 justify-center" accessibilityRole="button">
          <Text className="font-bold text-[#EF4444]">{t('common.retry')}</Text>
        </TouchableOpacity>
      ) : null}
    </View>
  );
}
