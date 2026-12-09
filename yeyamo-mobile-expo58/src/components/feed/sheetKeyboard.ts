import { Platform, TextInput } from 'react-native';
import { BottomSheetTextInput } from '@gorhom/bottom-sheet';
import { cssInterop } from 'nativewind';
import { useAnimatedKeyboard, useSharedValue } from 'react-native-reanimated';

/**
 * Clavier des feuilles du fil : deux mecanismes, un par plateforme.
 *
 * <p>iOS : `TextInput` classique, feuille immobile, champ releve par la hauteur
 * de `useAnimatedKeyboard`. `BottomSheetTextInput` y rendait la saisie
 * inutilisable.</p>
 *
 * <p>Android : `@gorhom/bottom-sheet` deplace la feuille lui-meme.
 * `useAnimatedKeyboard` de Reanimated ne doit JAMAIS y etre appele : il pose
 * des marges sur toute la fenetre (bandes claires derriere les barres systeme)
 * quand il ne detecte pas l'edge-to-edge.</p>
 */
const IS_ANDROID = Platform.OS === 'android';

if (IS_ANDROID) cssInterop(BottomSheetTextInput, { className: 'style' });

export const SheetTextInput = (IS_ANDROID ? BottomSheetTextInput : TextInput) as typeof TextInput;

function useIosKeyboardHeight(): { get: () => number } {
  return useAnimatedKeyboard().height;
}

function useNoKeyboardHeight(): { get: () => number } {
  return useSharedValue(0);
}

/** Hauteur dont le champ doit se relever lui-meme : toujours 0 sur Android. */
export const useSheetKeyboardHeight = IS_ANDROID ? useNoKeyboardHeight : useIosKeyboardHeight;

/**
 * Reglages Android de la feuille. `android_keyboardInputMode` garde sa valeur
 * par defaut `adjustPan` : avec `adjustResize`, la librairie attend une
 * reduction de fenetre qui n'a pas lieu en edge-to-edge.
 */
export function sheetKeyboardProps(topInset: number) {
  return IS_ANDROID
    ? { keyboardBehavior: 'fillParent', keyboardBlurBehavior: 'restore', topInset } as const
    : {};
}
