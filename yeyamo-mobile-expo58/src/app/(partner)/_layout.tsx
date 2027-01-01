import { useTypedT } from '@/features/language/useT';
import { useRef } from 'react';
import { Stack, router } from 'expo-router';
import { TouchableOpacity } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { PartnerStatusScreen } from '@/components/partner-dashboard/PartnerStatusScreen';
import { useCreationAccess } from '@/features/partner-dashboard/useCreationAccess';
import { LoadingState } from '@/components/ui/ViewStates';

/**
 * F6.4. L'écran d'ancrage de cette pile, et pourquoi il n'est PAS une modale.
 *
 * <p>Même cause et même correction que dans `(create)/_layout.tsx` : l'ancre
 * place `choice` sous les autres routes, mais l'avertissement d'expo-router
 * porte sur la PREMIÈRE route de la pile native déclarée modale, pas sur
 * l'absence d'ancre. `choice` est donc déclaré `card`, ce qui est déjà la façon
 * dont il était rendu.</p>
 */
export const unstable_settings = {
  anchor: 'choice',
};

/**
 * Le groupe de creation PARTENAIRE, et son garde (C5 K1.2).
 *
 * <p>Ce groupe n'avait aucun layout : ses huit ecrans etaient declares un a un
 * dans la pile racine, donc il n'existait aucun endroit ou poser une regle
 * commune. `(partner)/choice` portait bien un garde depuis C3, mais les sept
 * autres ecrans restaient atteignables par une route directe.</p>
 *
 * <p>`story` reste en `fullScreenModal`, exactement comme la pile racine le
 * declarait. `choice`, lui, est une carte : voir l'ancre ci-dessus.</p>
 */
export default function PartnerCreateLayout() {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const creation = useCreationAccess();

  /*
   * T2-A 4.1. Un navigateur DÉJÀ monté n'est jamais remplacé par une attente.
   *
   * <p>`isPartner` vient du magasin d'authentification, qui s'hydrate après le
   * premier rendu : la garde répondait donc « autorisé » (le cas explorateur),
   * puis « en chargement » dès que le compte apparaissait. Le layout remplaçait
   * alors son `<Stack>` par un écran d'attente, ce qui DÉTRUIT tous les écrans
   * de création déjà empilés — avec le média choisi et le texte en cours.</p>
   *
   * <p>Un refus réel, lui, remplace toujours le navigateur : un dossier devenu
   * `REJECTED` ou `SUSPENDED` doit fermer la porte, même en cours de session.
   * Seule l'ATTENTE est neutralisée une fois l'accès accordé.</p>
   */
  const everAllowed = useRef(false);
  if (creation.canCreate) everAllowed.current = true;
  if (creation.isLoading && !everAllowed.current) return <LoadingState label={translate('create.checkingYourAccount')} />;
  if (!creation.canCreate && !creation.isLoading) return <PartnerStatusScreen />;

  /*
   * T2-A 3.1 à 3.3. Options STATIQUES, et une présentation explicite par route.
   *
   * <p>Ce groupe ne souffrait pas du remontage : son layout et ses écrans
   * déclaraient la MÊME valeur de `headerShown`, donc rien ne changeait après le
   * montage — c'est précisément pourquoi « Créer un lieu » depuis le profil
   * fonctionnait quand l'onglet Créer fermait le clavier. Mais ses quatre étapes
   * de lieu n'avaient AUCUNE présentation déclarée : empilées au-dessus de
   * `choice`, qui est modale, elles en héritaient, et expo-router l'annonçait
   * route par route. `card` rétablit la déclaration sans changer le rendu.</p>
   */
  return (
    <Stack
      screenOptions={{
        headerShown: false,
        presentation: 'card',
        animation: 'slide_from_right',
        contentStyle: { backgroundColor: colors.background },
      }}
    >
      <Stack.Screen name="choice" options={{ presentation: 'card' }} />
      <Stack.Screen name="story" options={{ presentation: 'fullScreenModal' }} />
      <Stack.Screen name="add-place-step1" options={{ presentation: 'card' }} />
      <Stack.Screen name="add-place-step2" options={{ presentation: 'card' }} />
      {/* Les deux dernières étapes portent un en-tête. Il est déclaré ICI, et
          non depuis l'écran : une bascule de `headerShown` après le montage
          remonte l'écran et perd la saisie en cours. */}
      <Stack.Screen name="add-place-step3" options={{ ...placeHeader(colors, translate), presentation: 'card' }} />
      <Stack.Screen name="add-place-photos" options={{ ...placeHeader(colors, translate), presentation: 'card' }} />
      <Stack.Screen name="add-place-step4" options={{ ...placeHeader(colors, translate), presentation: 'card' }} />
      <Stack.Screen name="edit-place-photos" options={{ ...placeHeader(colors, translate), headerTitle: translate('partner.editPhotos'), presentation: 'card' }} />
      <Stack.Screen name="publication" options={{ presentation: 'card' }} />
      <Stack.Screen name="offer" options={{ presentation: 'card' }} />
    </Stack>
  );
}

/** L'en-tête commun des deux dernières étapes d'un lieu partenaire. */
function placeHeader(colors: { background: string; text: string }, translate: ReturnType<typeof useTypedT>) {
  return {
    headerShown: true,
    headerStyle: { backgroundColor: colors.background },
    headerTintColor: colors.text,
    headerTitle: translate('collections.addAPlace'),
    headerTitleStyle: { fontSize: 18, fontWeight: '600' as const },
    headerLeft: () => (
      <TouchableOpacity onPress={() => router.back()} className="ml-4" accessibilityRole="button" accessibilityLabel={translate('common.back')}>
        <Icon library="ionicons" name="arrow-back" size={24} color={colors.text} />
      </TouchableOpacity>
    ),
  };
}
