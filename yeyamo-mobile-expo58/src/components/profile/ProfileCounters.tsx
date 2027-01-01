import { useTypedT } from '@/features/language/useT';
import { Text, TouchableOpacity, View } from 'react-native';

import { useThemeStore } from '@/features/theme/theme.store';
import { formatCompteFr } from '@/utils/format';

/**
 * Les quatre compteurs d'un profil — G3 R55.
 *
 * <p><strong>Pourquoi ce composant existe.</strong> Les deux écrans de profil
 * montraient des compteurs DIFFÉRENTS, dans des ordres différents, avec deux
 * formateurs différents :</p>
 *
 * <ul>
 *   <li>son propre profil (`(tabs)/profile.tsx:243`) : Abonnements, Abonnés,
 *       « J'aime » — et `formatCompteFr` ;</li>
 *   <li>le profil public (`(profile)/[username].tsx:225`) : Abonnements,
 *       Abonnés, Publications — et un formateur `K` écrit sur place.</li>
 * </ul>
 *
 * <p>Aucun des deux n'en avait quatre, et aucun n'était dans l'ordre demandé.
 * Une seule source pour les deux écrans rend la divergence impossible : l'ordre,
 * les libellés et la mise en forme vivent ICI.</p>
 *
 * <p><strong>L'ordre est celui de la recette</strong>, et il ne se discute pas
 * au point d'appel : Publications, Abonnés, Abonnements, J'aime reçus. Les
 * appelants fournissent des nombres, pas une disposition.</p>
 *
 * <p><strong>Un tiret, jamais un zéro, tant que la réponse n'est pas
 * arrivée.</strong> `formatCompteFr` rend « — » pour `null` : afficher « 0
 * abonné » à quelqu'un qui en a quarante est une contre-vérité, et c'est
 * précisément ce que la règle de visibilité évite par ailleurs en n'affichant
 * AUCUN compteur sur un profil fermé.</p>
 */
export interface ProfileCountersProps {
  /** Publications publiées et publiques. `null` tant qu'on ne sait pas. */
  publications: number | null | undefined;
  followers: number | null | undefined;
  following: number | null | undefined;
  /** J'aime REÇUS : un agrégat, jamais la liste des personnes. */
  likesReceived: number | null | undefined;
  /** Ouvre la liste des abonnés, quand l'écran en propose une. */
  onFollowersPress?: () => void;
  /** Ouvre la liste des abonnements, quand l'écran en propose une. */
  onFollowingPress?: () => void;
}

export function ProfileCounters({
  publications,
  followers,
  following,
  likesReceived,
  onFollowersPress,
  onFollowingPress,
}: ProfileCountersProps) {
  const translate = useTypedT();
  return (
    <View className="mt-5 w-full flex-row items-center justify-center">
      <Counter value={publications} label={translate('profile.publications')} />
      <CounterDivider />
      <Counter value={followers} label={translate('profile.followers')} onPress={onFollowersPress} />
      <CounterDivider />
      <Counter value={following} label={translate('profile.following')} onPress={onFollowingPress} />
      <CounterDivider />
      <Counter value={likesReceived} label={translate('profile.likesReceived')} />
    </View>
  );
}

/**
 * Un compteur.
 *
 * <p>Touchable seulement quand il mène quelque part : un `TouchableOpacity`
 * désactivé reste un `TouchableOpacity`, et son rôle d'accessibilité
 * annoncerait un bouton qui ne fait rien.</p>
 */
function Counter({ value, label, onPress }: { value: number | null | undefined; label: string; onPress?: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  const content = (
    <>
      <Text className="text-base font-extrabold" style={{ color: colors.text }}>{formatCompteFr(value)}</Text>
      <Text className="mt-0.5 text-center text-[11px]" style={{ color: colors.textSecondary }}>{label}</Text>
    </>
  );
  if (!onPress) {
    return <View className="flex-1 items-center px-1">{content}</View>;
  }
  return (
    <TouchableOpacity
      onPress={onPress}
      className="flex-1 items-center px-1"
      /* 44 points de cible : quatre compteurs sur une ligne sont étroits. */
      style={{ minHeight: 44, justifyContent: 'center' }}
      hitSlop={{ top: 8, bottom: 8, left: 4, right: 4 }}
      accessibilityRole="button"
      accessibilityLabel={`${label} : ${formatCompteFr(value)}`}
    >
      {content}
    </TouchableOpacity>
  );
}

function CounterDivider() {
  const colors = useThemeStore((state) => state.colors);
  return <View className="h-8 w-px" style={{ backgroundColor: colors.border }} />;
}
