// Layout pour la section Collections
import { Stack } from 'expo-router';
import { useThemeStore } from '@/features/theme/theme.store';

/**
 * F6.4. Même défaut que dans `(create)` et `(partner)`, cherché puis corrigé ici.
 *
 * <p>Ce groupe déclare deux routes modales, `create` et `add-to-collection`, et
 * n'avait aucune ancre. Un lien profond vers l'une d'elles la plaçait donc en
 * première position de la pile native : expo-router la rendait comme une carte
 * et l'annonçait. L'ancre met `index`, qui n'est pas une modale, en dessous.</p>
 */
export const unstable_settings = {
  anchor: 'index',
};

export default function CollectionsLayout() {
  const colors = useThemeStore((state) => state.colors);
  return (
    <Stack
      screenOptions={{
        headerShown: false,
        animation: 'slide_from_right',
        contentStyle: { backgroundColor: colors.background },
      }}
    >
      <Stack.Screen name="index" />
      <Stack.Screen name="[id]" />
      <Stack.Screen
        name="create"
        options={{
          presentation: 'modal',
          animation: 'slide_from_bottom',
        }}
      />
      <Stack.Screen
        name="add-to-collection"
        options={{
          presentation: 'modal',
          animation: 'slide_from_bottom',
        }}
      />
    </Stack>
  );
}
