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
 * <p>L'ancre place `choice` sous les autres routes du groupe : un lien profond
 * vers une étape garde donc un écran en dessous, et le retour fonctionne.</p>
 *
 * <p>Mais l'ancre seule ne suffisait pas. expo-router n'avertit pas parce qu'une
 * route modale manque d'ancre : il avertit parce que la PREMIÈRE route de la
 * pile native est déclarée modale, et il le dit mot pour mot dans
 * `react-navigation/native-stack/views/NativeStackView.native.js:110` — « is the
 * first screen in its native stack, so it is rendered as a card. Add
 * unstable_settings.anchor to the stack layout to place a NON-MODAL screen
 * before this route. » Déclarer `anchor: 'choice'` désignait la modale
 * elle-même, donc la condition `index === 0 && isPresentationModal` restait
 * vraie et l'avertissement sortait toujours.</p>
 *
 * <p>La correction est donc la seconde moitié : `choice` est déclaré `card`.
 * Le rendu ne change pas d'un pixel, puisque expo-router le rendait DÉJÀ comme
 * une carte — c'est exactement ce que son message annonçait. Cela éteint du même
 * coup l'avertissement iOS des étapes empilées au-dessus (« uses presentation
 * "card" above a modal screen », même fichier, ligne 112), qui n'existait que
 * parce que `choice` se déclarait modale sous elles.</p>
 */
export const unstable_settings = {
  anchor: 'choice',
};

function getTitles(translate: ReturnType<typeof useTypedT>): Record<string, string> {
  return {
  event: translate('create.createAnOuting'),
  'event-location': translate('events.location'),
  'event-organization': translate('create.organizeOuting'),
  'event-settings': translate('create.outingVisibility'),
  'event-review': translate('create.reviewOuting'),
  'suggest-place-step1': translate('create.suggestPlace'),
  'suggest-place-step2': translate('create.placeLocation'),
  'suggest-place-details': translate('partner.placeDetails'),
  'suggest-place-review': translate('create.reviewSuggestion'),
  'culture-contribution': translate('create.shareKnowledge'),
};
}

export default function CreateLayout() {
  const translate = useTypedT();
  const titles = getTitles(translate);
  const colors = useThemeStore((state) => state.colors);
  /**
   * C5 K1.2. Le garde vit DANS le layout du groupe, et non dans chaque entree.
   *
   * <p>C'est ce qui ferme la derniere porte : tant que ce layout ne rend pas de
   * navigateur, aucun ecran enfant n'est monte -- ni par le bouton « + », ni par
   * celui du profil, ni par un lien profond, ni par une route tapee a la main.
   * Les entrees n'ont plus a decider chacune pour elle-meme, ce qui est
   * exactement ce qui les avait fait divergeer.</p>
   *
   * <p>Un EXPLORATEUR n'est pas concerne : `canCreate` vaut vrai pour lui, et
   * `useCreationAccess` ne declenche alors aucune requete.</p>
   */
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
  const headerOptions = {
    headerShown: true,
    headerStyle: { backgroundColor: colors.background },
    headerTintColor: colors.text,
    headerTitleStyle: { fontSize: 18, fontWeight: '600' as const },
    headerBackTitle: translate('common.back'),
    headerBackTitleVisible: false,
    contentStyle: { backgroundColor: colors.background },
  };

  /*
   * T2-A 3.1 et 3.2. TOUTES les options d'en-tête sont fixées ICI, une fois, et
   * aucune n'est plus basculée après le montage.
   *
   * <p><strong>La cause racine du clavier qui se ferme et du média qui
   * disparaît.</strong> Ce layout déclarait `choice` avec
   * `headerShown: false`, et `(create)/choice.tsx` rendait ensuite
   * `<Stack.Screen options={{ headerShown: true, … }} />` depuis l'intérieur de
   * l'écran. React Navigation voyait donc la visibilité de l'en-tête CHANGER sur
   * une modale, et l'avertissait mot pour mot : « Dynamically changing header's
   * visibility in modals will result in remounting the screen and losing all
   * local state. » `choice` étant le premier écran de cette pile, son remontage
   * recrée la pile native entière : tout écran empilé au-dessus — la création
   * d'une publication, les étapes d'un lieu — perd son état local. D'où le
   * clavier qui se ferme, l'image choisie qui ne s'affiche plus, et la
   * publication impossible.</p>
   *
   * <p>Un explorateur n'était pas épargné par principe : il l'était parce que son
   * parcours passait par `(partner)`, dont le layout et l'écran déclaraient la
   * MÊME valeur, donc sans changement et sans remontage. C'est la différence que
   * Daryl a mesurée entre l'onglet Créer et « Créer un lieu » depuis le profil.</p>
   *
   * <p>`presentation` est déclaré pour CHAQUE route : sans lui, une route
   * empilée au-dessus de `choice` — qui est modale — héritait de la modalité, ce
   * qu'expo-router annonçait route par route (« has no presentation option, so
   * it is shown as a modal because a modal screen is below it »). Les valeurs
   * reprennent le rendu actuel : `card` pour les étapes, `modal` pour la
   * publication, `fullScreenModal` pour la story.</p>
   */
  return <Stack screenOptions={{ ...headerOptions, headerShown: false, presentation: 'card' }}>
    <Stack.Screen
      name="choice"
      options={{
        ...headerOptions,
        // Voir l'ancre en haut de ce fichier : une première route de pile
        // native déclarée modale est rendue comme une carte de toute façon.
        presentation: 'card',
        // Exactement ce que l'écran posait lui-même : une barre vide, sans
        // flèche de retour. La fermeture se fait par le bouton rond en bas.
        headerTitle: '',
        headerLeft: () => null,
      }}
    />
    {Object.entries(titles).map(([name, title]) => (
      <Stack.Screen key={name} name={name} options={{ ...headerOptions, title, presentation: 'card' }} />
    ))}
    <Stack.Screen
      name="publication"
      options={{
        ...headerOptions,
        title: translate('create.newPost'),
        presentation: 'modal',
        // Le bouton de fermeture que l'écran rendait lui-même. Il ne dépend que
        // du routeur, donc il appartient au layout.
        headerLeft: () => (
          <TouchableOpacity
            onPress={() => router.back()}
            className="ml-3 h-11 w-11 items-center justify-center"
            accessibilityRole="button"
            accessibilityLabel={translate('common.close')}
          >
            <Icon name="close" size={24} color={colors.text} />
          </TouchableOpacity>
        ),
      }}
    />
    <Stack.Screen name="story" options={{ headerShown: false, presentation: 'fullScreenModal' }} />
    <Stack.Screen name="artwork" options={{ headerShown: false, presentation: 'card' }} />
  </Stack>;
}
