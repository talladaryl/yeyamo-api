import { ActivityIndicator, Text, TouchableOpacity, View, type StyleProp, type ViewStyle } from 'react-native';
import { Feather } from '@expo/vector-icons';
import { useThemeStore } from '@/features/theme/theme.store';
import {
  POST_ACTION_BUTTON_HEIGHT,
  POST_ACTION_ICON_SIZE,
  POST_ACTION_MIN_TOUCH_SIZE,
  postActionVerticalSlop,
} from './post-action-button.metrics';

/**
 * Le bouton d'action d'une publication ou d'une carte (T2-D 2.1).
 *
 * <p><strong>Ce qui n'allait pas.</strong> Chaque surface dessinait son propre
 * bouton. Dans le fil, « Accéder au groupe » faisait 48 de haut
 * (`min-h-12 py-3`) et toute la largeur du panneau, posé sur le média : un
 * bouton plus imposant que la légende de la publication. Sur la page d'un
 * événement, le même bouton faisait 52 (`min-h-13 py-3.5`). Rien ne garantissait
 * une zone tactile suffisante, ni la même famille visuelle d'un écran à
 * l'autre.</p>
 *
 * <p><strong>La règle, une seule fois ici.</strong> Hauteur visuelle 36, zone
 * tactile portée à 44 par `hitSlop` — le doigt garde sa cible sans que le bouton
 * occupe l'écran —, texte 14 semi-gras, icône Feather 16, rayon 12, fond plat,
 * largeur ajustée au contenu.</p>
 *
 * <p><strong>Pourquoi `hitSlop` et non une hauteur de 44.</strong> La contrainte
 * d'accessibilité porte sur la zone TOUCHABLE, pas sur le dessin. `hitSlop`
 * étend la première sans gonfler le second : c'est la seule façon d'avoir à la
 * fois un bouton discret et une cible confortable.</p>
 *
 * <p><strong>`fullWidth` est réservé aux pages de détail</strong> pour l'action
 * principale — réserver, obtenir un billet (T2-D 2.2). Dans le fil, un bouton
 * pleine largeur est précisément ce que cette phase corrige.</p>
 */

/** Les mesures vivent dans `post-action-button.metrics.ts`, verifiable par le harnais. */
export { POST_ACTION_BUTTON_HEIGHT, POST_ACTION_MIN_TOUCH_SIZE, POST_ACTION_ICON_SIZE };

/** De quoi porter 36 à 44 : 4 en haut, 4 en bas. */
const VERTICAL_SLOP = postActionVerticalSlop();

export type PostActionButtonVariant = 'primary' | 'secondary' | 'overlay';

export interface PostActionButtonProps {
  label: string;
  onPress: () => void;
  /** Icône Feather posée avant le libellé. */
  icon?: string;
  /** Icône Feather posée après le libellé, « chevron-right » le plus souvent. */
  trailingIcon?: string;
  /**
   * `primary` : fond de marque, pour l'action attendue. `secondary` : contour
   * neutre. `overlay` : posé SUR un média, donc toujours sur fond sombre quel
   * que soit le thème.
   */
  variant?: PostActionButtonVariant;
  disabled?: boolean;
  isLoading?: boolean;
  /** Pleine largeur : UNIQUEMENT l'action principale d'une page de détail. */
  fullWidth?: boolean;
  accessibilityLabel?: string;
  /** Marges extérieures posées par l'appelant. */
  className?: string;
  style?: StyleProp<ViewStyle>;
}

export function PostActionButton({
  label,
  onPress,
  icon,
  trailingIcon,
  variant = 'primary',
  disabled = false,
  isLoading = false,
  fullWidth = false,
  accessibilityLabel,
  className,
  style,
}: PostActionButtonProps) {
  const colors = useThemeStore((state) => state.colors);
  const inactive = disabled || isLoading;

  const tones = variant === 'overlay'
    ? { background: 'rgba(255, 255, 255, 0.16)', border: 'rgba(255, 255, 255, 0.22)', content: '#FFFFFF' }
    : variant === 'secondary'
      ? { background: colors.card, border: colors.border, content: colors.text }
      : { background: colors.primary, border: colors.primary, content: '#FFFFFF' };

  return (
    <TouchableOpacity
      onPress={onPress}
      disabled={inactive}
      activeOpacity={0.85}
      // La zone tactile passe de 36 a 44 sans changer le dessin. Verticalement
      // seulement : sur Android, un debord qui sort du cadre du parent n'atteint
      // pas l'enfant (T2-D 3.0), et la largeur est garantie par `minWidth`.
      hitSlop={{ top: VERTICAL_SLOP, bottom: VERTICAL_SLOP }}
      accessibilityRole="button"
      accessibilityLabel={accessibilityLabel ?? label}
      accessibilityState={{ disabled: inactive, busy: isLoading }}
      className={`flex-row items-center justify-center rounded-xl border px-3.5 ${fullWidth ? 'w-full' : 'self-start'} ${className ?? ''}`.trim()}
      style={[
        {
          height: POST_ACTION_BUTTON_HEIGHT,
          // La cible horizontale, garantie sans debord : un libelle tres court
          // ne doit pas produire un bouton plus etroit que 44.
          minWidth: POST_ACTION_MIN_TOUCH_SIZE,
          backgroundColor: tones.background,
          borderColor: tones.border,
          // Désactivé : le bouton RESTE visible et lisible, simplement atténué.
          // Le faire disparaître ferait croire que l'action n'existe pas.
          opacity: inactive ? 0.55 : 1,
        },
        style,
      ]}
    >
      {isLoading ? (
        <ActivityIndicator size="small" color={tones.content} />
      ) : (
        <>
          {icon ? <Feather name={icon as never} size={POST_ACTION_ICON_SIZE} color={tones.content} /> : null}
          <Text
            className={`text-sm font-semibold ${icon ? 'ml-2' : ''}`}
            numberOfLines={1}
            style={{ color: tones.content }}
          >
            {label}
          </Text>
          {trailingIcon ? (
            <View className="ml-1.5">
              <Feather name={trailingIcon as never} size={POST_ACTION_ICON_SIZE} color={tones.content} />
            </View>
          ) : null}
        </>
      )}
    </TouchableOpacity>
  );
}
