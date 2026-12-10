import { Stack } from 'expo-router';
import { useThemeStore } from '@/features/theme/theme.store';
import { PartnerStatusScreen } from '@/components/partner-dashboard/PartnerStatusScreen';
import { useCreationAccess } from '@/features/partner-dashboard/useCreationAccess';
import { LoadingState } from '@/components/ui/ViewStates';

/**
 * Le groupe de creation PARTENAIRE, et son garde (C5 K1.2).
 *
 * <p>Ce groupe n'avait aucun layout : ses huit ecrans etaient declares un a un
 * dans la pile racine, donc il n'existait aucun endroit ou poser une regle
 * commune. `(partner)/choice` portait bien un garde depuis C3, mais les sept
 * autres ecrans restaient atteignables par une route directe.</p>
 *
 * <p>Les presentations modales suivent ici : `choice` en `modal` et `story` en
 * `fullScreenModal`, exactement comme la pile racine les declarait.</p>
 */
export default function PartnerCreateLayout() {
  const colors = useThemeStore((state) => state.colors);
  const creation = useCreationAccess();

  if (creation.isLoading) return <LoadingState label="Vérification de votre compte…" />;
  if (!creation.canCreate) return <PartnerStatusScreen />;

  return (
    <Stack
      screenOptions={{
        headerShown: false,
        animation: 'slide_from_right',
        contentStyle: { backgroundColor: colors.background },
      }}
    >
      <Stack.Screen name="choice" options={{ presentation: 'modal' }} />
      <Stack.Screen name="story" options={{ presentation: 'fullScreenModal' }} />
    </Stack>
  );
}
