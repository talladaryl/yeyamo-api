import { useEffect } from 'react';
import { Text, View } from 'react-native';
import Animated, { FadeIn, FadeOut } from 'react-native-reanimated';
import { useThemeStore } from '@/features/theme/theme.store';

/** Durée d'affichage, assez longue pour être lue sans gêner le défilement. */
const VISIBLE_MS = 2500;

export interface FeedEphemeralMessageProps {
  message: string | null;
  /** Distance au bas de l'écran : la barre de navigation et sa marge. */
  bottomInset: number;
  onHide: () => void;
}

/**
 * Message éphémère du Feed.
 *
 * <p>L'application n'a ni toast ni snackbar partagé, et un {@code Alert} pour
 * confirmer un « Pas intéressé » demanderait un geste de plus pour un retour
 * qui doit être silencieux. Le message s'affiche donc juste au-dessus de la
 * barre de navigation et disparaît seul.</p>
 */
export function FeedEphemeralMessage({ message, bottomInset, onHide }: FeedEphemeralMessageProps) {
  const colors = useThemeStore((state) => state.colors);

  useEffect(() => {
    if (!message) return;
    const timer = setTimeout(onHide, VISIBLE_MS);
    return () => clearTimeout(timer);
  }, [message, onHide]);

  if (!message) return null;

  return (
    <Animated.View
      entering={FadeIn.duration(150)}
      exiting={FadeOut.duration(150)}
      pointerEvents="none"
      style={{ position: 'absolute', left: 16, right: 16, bottom: bottomInset }}
    >
      <View
        className="rounded-xl px-4 py-3"
        style={{ backgroundColor: colors.surfaceElevated }}
        accessibilityRole="alert"
        accessibilityLiveRegion="polite"
      >
        <Text className="text-sm font-semibold" style={{ color: colors.text }}>{message}</Text>
      </View>
    </Animated.View>
  );
}
