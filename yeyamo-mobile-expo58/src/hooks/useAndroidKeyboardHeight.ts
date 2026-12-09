import { useEffect, useState } from 'react';
import { Keyboard, Platform } from 'react-native';

/**
 * Hauteur du clavier Android, barre de navigation systeme deduite. Vaut 0
 * quand il est ferme, et toujours 0 hors Android.
 *
 * <p>Lit les evenements `Keyboard` de React Native. Ne pas remplacer par
 * `useAnimatedKeyboard` de Reanimated : sur Android, il pose des marges sur
 * toute la fenetre des qu'il ne detecte pas l'edge-to-edge.</p>
 */
export function useAndroidKeyboardHeight(): number {
  const [height, setHeight] = useState(0);

  useEffect(() => {
    if (Platform.OS !== 'android') return undefined;
    const show = Keyboard.addListener('keyboardDidShow', (event) => setHeight(event.endCoordinates.height));
    const hide = Keyboard.addListener('keyboardDidHide', () => setHeight(0));
    return () => {
      show.remove();
      hide.remove();
    };
  }, []);

  return height;
}
