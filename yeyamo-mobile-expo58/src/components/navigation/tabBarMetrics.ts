import { useWindowDimensions } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

/**
 * Les dimensions réelles de la barre de navigation, en un seul endroit.
 *
 * <p>La barre est une pastille flottante : elle ne touche aucun bord, elle est
 * centrée, et sa largeur dépend de celle de l'écran. Ces nombres n'existaient
 * que dans le `tabBarStyle` de `(tabs)/_layout.tsx`, et tout ce qui devait se
 * placer par rapport à la barre les redevinait : `useYeyamoTabBarHeight` en
 * reconstruisait la hauteur, et la barre de progression vidéo se posait à une
 * distance approchée du bas de l'écran, donc jamais exactement sur le bord haut
 * de la barre.</p>
 *
 * <p>Changer une valeur ici déplace la barre elle-même : c'est voulu, c'est la
 * seule définition.</p>
 */

/** Hauteur de la pastille. */
export const TAB_BAR_HEIGHT = 64;
/** Rayon de la pastille : la moitié de sa hauteur, donc des bords en demi-cercle. */
export const TAB_BAR_RADIUS = 32;
/** Largeur maximale, pour que la barre ne s'étire pas sur une tablette. */
export const TAB_BAR_MAX_WIDTH = 460;
/** Marge basse minimale, là où l'appareil n'a pas d'encoche basse. */
export const TAB_BAR_MIN_BOTTOM = 10;
/** Respiration entre le haut de la barre et le contenu qu'elle ne doit pas couvrir. */
export const TAB_BAR_CONTENT_GAP = 8;

/** Part de la largeur d'écran occupée par la barre : plus l'écran est large, moins elle en prend. */
export function tabBarHorizontalRatio(screenWidth: number): number {
  return screenWidth < 360 ? 0.92 : screenWidth < 430 ? 0.86 : 0.82;
}

export function tabBarWidth(screenWidth: number): number {
  return Math.min(Math.round(screenWidth * tabBarHorizontalRatio(screenWidth)), TAB_BAR_MAX_WIDTH);
}

/** Marge latérale de la barre, identique à gauche et à droite puisqu'elle est centrée. */
export function tabBarHorizontalMargin(screenWidth: number): number {
  return Math.round((screenWidth - tabBarWidth(screenWidth)) / 2);
}

export function tabBarBottom(safeAreaBottom: number): number {
  return Math.max(safeAreaBottom, TAB_BAR_MIN_BOTTOM);
}

export interface TabBarMetrics {
  height: number;
  width: number;
  /** Marge latérale gauche, en pixels depuis le bord de l'écran. */
  left: number;
  /** Marge latérale droite, égale à `left`. */
  right: number;
  /** Distance entre le bas de l'écran et le bas de la barre. */
  bottom: number;
  /** Distance entre le bas de l'écran et le **bord haut** de la barre. */
  top: number;
  /** Ce que la barre rend inaccessible, respiration comprise. */
  obstruction: number;
}

export function tabBarMetrics(screenWidth: number, safeAreaBottom: number): TabBarMetrics {
  const width = tabBarWidth(screenWidth);
  const margin = tabBarHorizontalMargin(screenWidth);
  const bottom = tabBarBottom(safeAreaBottom);
  return {
    height: TAB_BAR_HEIGHT,
    width,
    left: margin,
    right: margin,
    bottom,
    top: bottom + TAB_BAR_HEIGHT,
    obstruction: bottom + TAB_BAR_HEIGHT + TAB_BAR_CONTENT_GAP,
  };
}

/** Les mêmes mesures, pour un écran monté. */
export function useYeyamoTabBarMetrics(): TabBarMetrics {
  const { width } = useWindowDimensions();
  const insets = useSafeAreaInsets();
  return tabBarMetrics(width, insets.bottom);
}
