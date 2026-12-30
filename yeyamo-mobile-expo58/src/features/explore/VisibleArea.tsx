import { createContext, useContext, useMemo, useRef, useState } from 'react';
import { View } from 'react-native';
import type { LayoutChangeEvent, NativeScrollEvent, NativeSyntheticEvent } from 'react-native';
import { isSectionVisible, type SectionBox } from '@/features/explore/section-visibility';

/**
 * Qui est sous les yeux, et si la liste bouge (F1.3).
 *
 * <p><strong>Pourquoi un contexte et non des props.</strong> L'écran d'Explorer
 * empile ses sections à travers plusieurs composants intermédiaires
 * (`TrendRail`, `PlaceRailCard`, …). Faire descendre `isVisible` et
 * `isScrolling` de main en main obligerait à modifier chacun d'eux, pour une
 * information qui ne les concerne pas — ils ne font que placer des cartes. Le
 * contexte la met à disposition là où elle sert : dans la bande média.</p>
 *
 * <p>Les valeurs par défaut sont les plus PRUDENTES : hors de tout fournisseur,
 * une carte se croit invisible et ne lance aucun minuteur. Une carte oubliée hors
 * du fournisseur ne peut donc pas faire chauffer le téléphone en silence.</p>
 */
const ScrollStateContext = createContext<{
  scrollY: number;
  viewportHeight: number;
  isScrolling: boolean;
  isFocused: boolean;
}>({
  scrollY: 0,
  viewportHeight: 0,
  isScrolling: false,
  isFocused: false,
});

const VisibilityContext = createContext<boolean>(false);

/**
 * La bande média d'une carte lit ces trois-là.
 *
 * <p><strong>Pourquoi `isFocused` passe par ici (régression F1).</strong> La
 * bande média appelait `useIsFocused()` de `@react-navigation/native`. Or
 * expo-router 58 ne dépend plus du tout de React Navigation : il n'en monte
 * aucun conteneur, donc le contexte lu n'existait nulle part dans l'arbre et
 * l'écran Explorer tombait à l'ouverture. Le focus est désormais calculé UNE
 * FOIS par l'écran, avec le crochet d'expo-router, et descendu par ce
 * contexte : aucun composant de liste n'interroge plus la navigation.</p>
 */
export function useCardVisibility(): { isVisible: boolean; isScrolling: boolean; isFocused: boolean } {
  const isVisible = useContext(VisibilityContext);
  const { isScrolling, isFocused } = useContext(ScrollStateContext);
  return { isVisible, isScrolling, isFocused };
}

/**
 * Les gestionnaires à poser sur le `ScrollView` vertical de l'écran.
 *
 * <p>`onScroll` est limité à 16 ms : c'est la cadence d'un écran à 60 images par
 * seconde, et au-delà on recalculerait des visibilités que personne ne voit
 * changer. Le drapeau de défilement suit le DOIGT comme l'inertie : les deux
 * paires de rappels sont nécessaires, un glissement court ne produisant jamais
 * d'événement d'inertie.</p>
 */
export function useScrollState(isFocused = false) {
  const [scrollY, setScrollY] = useState(0);
  const [viewportHeight, setViewportHeight] = useState(0);
  const [isScrolling, setIsScrolling] = useState(false);

  const value = useMemo(
    () => ({ scrollY, viewportHeight, isScrolling, isFocused }),
    [isFocused, isScrolling, scrollY, viewportHeight],
  );

  const handlers = useMemo(
    () => ({
      scrollEventThrottle: 16,
      onScroll: (event: NativeSyntheticEvent<NativeScrollEvent>) => {
        setScrollY(event.nativeEvent.contentOffset.y);
        // La hauteur visible vient de la liste elle-meme : pas besoin de la
        // mesurer a part, et elle suit une rotation de l'ecran.
        setViewportHeight(event.nativeEvent.layoutMeasurement.height);
      },
      onLayout: (event: LayoutChangeEvent) => setViewportHeight(event.nativeEvent.layout.height),
      onScrollBeginDrag: () => setIsScrolling(true),
      onScrollEndDrag: () => setIsScrolling(false),
      onMomentumScrollBegin: () => setIsScrolling(true),
      onMomentumScrollEnd: () => setIsScrolling(false),
    }),
    [],
  );

  return { handlers, value, Provider: ScrollStateContext.Provider };
}

/**
 * Une section dont les cartes ne défilent que lorsqu'elle est à l'écran.
 *
 * <p>Elle mesure sa propre position une fois posée (`onLayout`) et la compare à
 * la fenêtre visible. Tant qu'elle n'est pas mesurée, elle se déclare invisible —
 * l'état prudent.</p>
 */
export function VisibleArea({ children }: { children: React.ReactNode }) {
  const { scrollY, viewportHeight } = useContext(ScrollStateContext);
  const [box, setBox] = useState<SectionBox | null>(null);
  // La mesure ne change pas a chaque defilement : on evite de la reposer pour
  // rien, ce qui provoquerait un rendu de toutes les cartes de la section.
  const lastBox = useRef<SectionBox | null>(null);

  const visible = isSectionVisible({ section: box, scrollY, viewportHeight });

  return (
    <View
      onLayout={(event: LayoutChangeEvent) => {
        const { y, height } = event.nativeEvent.layout;
        const previous = lastBox.current;
        if (previous && Math.abs(previous.top - y) < 1 && Math.abs(previous.height - height) < 1) return;
        const next = { top: y, height };
        lastBox.current = next;
        setBox(next);
      }}
    >
      <VisibilityContext.Provider value={visible}>{children}</VisibilityContext.Provider>
    </View>
  );
}
