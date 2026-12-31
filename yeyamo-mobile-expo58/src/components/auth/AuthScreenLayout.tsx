import { useState, type ReactNode } from 'react';
import { KeyboardAvoidingView, Platform, ScrollView, View, type LayoutChangeEvent } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { LanguageSelector } from '@/components/language/LanguageSelector';
import { useThemeStore } from '@/features/theme/theme.store';

/**
 * Le gabarit des écrans d'avant connexion (T1.1).
 *
 * <p><strong>Ce qui n'allait pas.</strong> Sur l'écran de connexion, le
 * sélecteur vivait DANS la bande rouge, et la carte blanche remontait de
 * 36 points par-dessus (`-mt-9`) : elle recouvrait presque tout le sélecteur.
 * Le texte d'accueil de la bande, posé dans une rangée `justify-between` sans
 * aucune contrainte de largeur, était en plus rogné horizontalement en
 * « Wel… ». Deux défauts distincts, l'un vertical et l'autre horizontal.</p>
 *
 * <p><strong>Ce que ce gabarit garantit.</strong></p>
 *
 * <ul>
 *   <li>le sélecteur est rendu dans l'EN-TÊTE, hors de la carte, avec un
 *       `zIndex` qui le garde au-dessus quoi qu'il arrive ;</li>
 *   <li>la marge haute de la carte est CALCULÉE depuis la hauteur réellement
 *       mesurée de l'en-tête, jamais figée : c'est `onLayout` qui la donne, donc
 *       elle suit la taille de police du système et l'encart de la zone sûre ;</li>
 *   <li>l'écart entre le bas du sélecteur et le haut de la carte vaut au moins
 *       {@link GAP_UNDER_HEADER} points ;</li>
 *   <li>l'espacement bas de la carte vaut l'encart de la zone sûre plus
 *       {@link BOTTOM_SPACING}, et rien de plus : plus aucun grand vide fixe.</li>
 * </ul>
 *
 * <p>Un seul gabarit pour les cinq écrans, pour qu'il n'existe pas cinq réglages
 * à la main qui divergeront.</p>
 */

/** L'écart minimal entre le bas de l'en-tête et le haut de la carte. */
export const GAP_UNDER_HEADER = 12;

/** Ce qui s'ajoute à l'encart bas de la zone sûre, et rien d'autre. */
export const BOTTOM_SPACING = 24;

/**
 * De combien la carte remonte sur la bannière.
 *
 * <p>Zéro quand il n'y a pas de bannière : sans fond coloré derrière, un
 * chevauchement n'aurait rien à révéler.</p>
 */
const CARD_OVERLAP = 36;

export function AuthScreenLayout({
  children,
  leading,
  overlay,
  testID,
  rounded = false,
}: {
  children: ReactNode;
  /** Ce qui se place à GAUCHE du sélecteur : un bouton retour, un titre. */
  leading?: ReactNode;
  /**
   * Ce qui vit HORS du défilement : une fenêtre modale.
   *
   * <p>`Modal` de React Native se rend dans sa propre fenêtre native, donc
   * au-dessus de tout quel que soit le `zIndex` de l'en-tête. Lui donner sa
   * place ici le garde néanmoins hors du `ScrollView`, où il n'a rien à faire.</p>
   */
  overlay?: ReactNode;
  testID: string;
  /** Vrai quand la carte doit remonter sur la bannière, coins arrondis. */
  rounded?: boolean;
}) {
  const colors = useThemeStore((state) => state.colors);
  const insets = useSafeAreaInsets();
  /*
   * La hauteur RÉELLE de la rangée d'en-tête. Tant qu'elle n'est pas mesurée,
   * on retient une hauteur plancher : le sélecteur fait au moins 44 points de
   * haut, plus son cadre. Le premier rendu n'est donc jamais chevauché non plus.
   */
  const [headerHeight, setHeaderHeight] = useState(56);
  const measureHeader = (event: LayoutChangeEvent) => {
    const measured = event.nativeEvent.layout.height;
    if (measured > 0 && Math.abs(measured - headerHeight) > 1) setHeaderHeight(measured);
  };

  const overlap = rounded ? CARD_OVERLAP : 0;
  /*
   * La bannière doit descendre sous le sélecteur d'au moins l'écart demandé,
   * PLUS ce que la carte va reprendre en remontant. C'est ce calcul qui
   * remplace la hauteur figée `h-48` de l'ancien écran.
   */
  const bannerHeight = headerHeight + GAP_UNDER_HEADER + overlap;

  return (
    <SafeScreen>
      <KeyboardAvoidingView behavior={Platform.OS === 'ios' ? 'padding' : 'height'} className="flex-1">
        <ScrollView
          testID={`${testID}-scroll`}
          keyboardShouldPersistTaps="handled"
          showsVerticalScrollIndicator={false}
          contentContainerStyle={{ flexGrow: 1 }}
        >
          {/*
            * T1.1 : une couleur UNIE, prise dans les jetons du thème.
            *
            * <p>C'était un `LinearGradient` à trois arrêts rouges, ce qui viole
            * la règle du design plat. Il n'est pas conservé en fond absolu : il
            * est remplacé. La hauteur est posée en `style`, donc elle ne dépend
            * plus de `className` sur un composant tiers — NativeWind ne
            * l'applique qu'aux composants enregistrés par `cssInterop`, et
            * aucun ne l'est dans ce dépôt.</p>
            */}
          <View style={{ height: bannerHeight, backgroundColor: rounded ? colors.primary : colors.background }}>
            {/*
              * zIndex ET elevation : le premier suffit sur iOS, Android exige le
              * second. C'est ce qui garde le sélecteur au-dessus de la carte
              * quel que soit l'ordre de rendu.
              */}
            <View
              onLayout={measureHeader}
              className="flex-row items-center px-6 pt-2"
              style={{ zIndex: 20, elevation: 20 }}
            >
              {/* `flex-1` et `shrink` : c'est l'absence de contrainte ici qui
                * rognait le texte d'accueil en « Wel… ». */}
              <View className="mr-3 flex-1 shrink">{leading}</View>
              <LanguageSelector testID={`language-selector-${testID}`} />
            </View>
          </View>

          <View
            className="flex-1 px-6"
            style={{
              backgroundColor: colors.background,
              marginTop: -overlap,
              borderTopLeftRadius: rounded ? 34 : 0,
              borderTopRightRadius: rounded ? 34 : 0,
              paddingTop: rounded ? 20 : 8,
              // L'espacement bas, et rien d'autre : plus aucun vide fixe.
              paddingBottom: insets.bottom + BOTTOM_SPACING,
            }}
          >
            {children}
          </View>
        </ScrollView>
      </KeyboardAvoidingView>
      {overlay}
    </SafeScreen>
  );
}
