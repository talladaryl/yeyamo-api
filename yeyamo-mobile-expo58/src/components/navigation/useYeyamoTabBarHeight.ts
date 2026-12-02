import { useYeyamoTabBarMetrics } from './tabBarMetrics';

/**
 * Ce que la barre flottante rend inaccessible en bas de l'ecran, respiration
 * comprise.
 *
 * <p>Reconstruisait ces nombres a la main (`64 + Math.max(insets.bottom, 10) +
 * 8`) : ils vivent maintenant dans `tabBarMetrics`, avec le style qui dessine
 * la barre. La valeur rendue est identique au pixel.</p>
 */
export function useYeyamoTabBarHeight() {
  return useYeyamoTabBarMetrics().obstruction;
}
