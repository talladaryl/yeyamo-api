import { Stack } from 'expo-router';
import { useThemeStore } from '@/features/theme/theme.store';
import { PartnerStatusScreen } from '@/components/partner-dashboard/PartnerStatusScreen';
import { useCreationAccess } from '@/features/partner-dashboard/useCreationAccess';
import { LoadingState } from '@/components/ui/ViewStates';

const titles: Record<string, string> = {
  event: 'Créer une sortie',
  'event-location': 'Lieu de la sortie',
  'event-organization': 'Organisation de la sortie',
  'event-settings': 'Visibilité de la sortie',
  'event-review': 'Vérifier la sortie',
  'suggest-place-step1': 'Suggérer un lieu',
  'suggest-place-step2': 'Localisation du lieu',
  'suggest-place-details': 'Détails du lieu',
  'suggest-place-review': 'Vérifier la suggestion',
  'culture-contribution': 'Transmettre un savoir',
};

export default function CreateLayout() {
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
  if (creation.isLoading) return <LoadingState label="Vérification de votre compte…" />;
  if (!creation.canCreate) return <PartnerStatusScreen />;
  const headerOptions = {
    headerShown: true,
    headerStyle: { backgroundColor: colors.background },
    headerTintColor: colors.text,
    headerTitleStyle: { fontSize: 18, fontWeight: '600' as const },
    headerBackTitle: 'Retour',
    headerBackTitleVisible: false,
    contentStyle: { backgroundColor: colors.background },
  };

  return <Stack screenOptions={{ ...headerOptions, headerShown: false }}>
    <Stack.Screen name="choice" options={{ headerShown: false, presentation: 'modal' }} />
    {Object.entries(titles).map(([name, title]) => <Stack.Screen key={name} name={name} options={{ ...headerOptions, title }} />)}
    {/* C6b E2. La presentation est declaree explicitement. Sans elle,
        expo-router avertissait « Route "publication" has no presentation
        option, so it is shown as a modal because a modal screen is below
        it » : le comportement etait deduit de la presence de `choice`
        au-dessus. C'est le MEME comportement qu'avant -- une feuille
        modale -- mais il ne depend plus de l'ordre des declarations. */}
    <Stack.Screen name="publication" options={{ ...headerOptions, title: 'Créer une publication', presentation: 'modal' }} />
    <Stack.Screen name="story" options={{ headerShown: false, presentation: 'fullScreenModal' }} />
  </Stack>;
}
