import { Platform } from 'react-native';
import { useIsFocused } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { NavigationBar } from 'expo-navigation-bar';

/**
 * Icones systeme claires pour les ecrans a fond noir, quel que soit le theme.
 *
 * <p>Limite a l'ecran affiche : les onglets restent montes quand on en change,
 * et leurs reglages s'appliqueraient sinon aux ecrans clairs. Android
 * uniquement.</p>
 */
export function AndroidLightSystemBars() {
  const isFocused = useIsFocused();
  if (Platform.OS !== 'android' || !isFocused) return null;

  return (
    <>
      <StatusBar style="light" />
      <NavigationBar style="light" />
    </>
  );
}
