import { useEffect, useMemo, useRef, useState } from 'react';
import { AccessibilityInfo, Animated, AppState, Text, View } from 'react-native';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { VideoPlayBadge } from '@/components/media/VideoPlayBadge';
import { useThemeStore } from '@/features/theme/theme.store';
import { useCardVisibility } from '@/features/explore/VisibleArea';
import { mediaThumbnailUrl } from '@/services/api/contracts';
import {
  CARD_AUTOPLAY_FADE_MS,
  CARD_AUTOPLAY_INTERVAL_MS,
  cardCounterLabel,
  cardPrefetchIndexes,
  nextCardIndex,
  shouldAutoplay,
} from '@/features/explore/card-autoplay';

export interface CardMediaStripProps {
  /** La galerie, couverture en premier. */
  mediaIds: string[];
  /** Repli pour un média sans identifiant (lieu d'avant la galerie). */
  fallbackUrl?: string | null;
  width: number;
  height: number;
  /**
   * La carte est dans la zone visible.
   *
   * <p>Facultative : par défaut elle vient du contexte posé par `VisibleArea`,
   * ce qui évite de la faire descendre à travers chaque composant
   * intermédiaire. La passer explicitement l'emporte, pour un appelant qui sait
   * mieux -- un écran qui n'utilise pas ce contexte, par exemple.</p>
   */
  isVisible?: boolean;
  /** La liste défile sous le doigt. Même règle que `isVisible`. */
  isScrolling?: boolean;
  /** Un appui long est en cours sur la carte. */
  longPressing?: boolean;
  /** Les identifiants des médias qui sont des vidéos, s'ils sont connus. */
  videoMediaIds?: string[];
  /** Les coins arrondis de la carte, repris tels quels. */
  borderRadius?: number;
}

/**
 * La partie haute d'une carte d'Explorer : la couverture, puis les suivantes (F1.3).
 *
 * <p><strong>Aucun geste de balayage ici.</strong> Les images s'enchaînent toutes
 * seules, en FONDU, et la carte ne capte rien : le balayage horizontal reste
 * celui de la liste, et l'appui reste celui de la carte, qui ouvre la page de
 * détail. Un carrousel à glisser dans une carte volerait le geste de la liste --
 * c'est la raison pour laquelle le défilement page par page reste réservé aux
 * pages de détail et au fil (F1.2).</p>
 *
 * <p><strong>Un seul minuteur, et seulement pour une carte visible.</strong> Il
 * est créé quand toutes les conditions de `shouldAutoplay` sont réunies et
 * détruit dès que l'une tombe : carte sortie de l'écran, application en
 * arrière-plan, écran qui perd le focus, liste qui défile, appui long. L'effet
 * dépend de la valeur booléenne elle-même, donc React le démonte et le remonte à
 * chaque changement -- il ne peut pas en rester deux.</p>
 *
 * <p><strong>Réduire les animations.</strong> Quand l'option est active sur le
 * téléphone, rien ne bouge : la couverture reste, avec la pastille « 1/N » qui
 * annonce qu'il y a d'autres images sur la page de détail.</p>
 *
 * <p><strong>Vignettes seulement.</strong> Une carte fait 120 à 160 points de
 * large ; elle n'affiche jamais l'original. Et seule la page SUIVANTE est
 * préchargée, pas la galerie entière.</p>
 *
 * <p><strong>Une vidéo ne se lit jamais dans une carte.</strong> Elle montre sa
 * vignette avec le badge de lecture, et c'est tout -- plusieurs lecteurs ouverts
 * dans une liste tiendraient autant de décodeurs sur le téléphone.</p>
 */
export function CardMediaStrip({
  mediaIds,
  fallbackUrl,
  width,
  height,
  isVisible,
  isScrolling,
  longPressing = false,
  videoMediaIds,
  borderRadius,
}: CardMediaStripProps) {
  const colors = useThemeStore((state) => state.colors);
  /*
   * REGRESSION F1, corrigee. Cette ligne appelait `useIsFocused()` de
   * `@react-navigation/native`. expo-router 58 ne depend plus de React
   * Navigation -- sa seule copie dans node_modules vient de
   * `@react-navigation/bottom-tabs` -- donc aucun conteneur de navigation
   * n'etait monte, et le crochet jetait « Couldn't find a navigation object »
   * a chaque ouverture d'Explorer. Le focus vient maintenant de l'ECRAN, par le
   * contexte : un composant de liste ne doit rien demander a la navigation.
   */
  const fromContext = useCardVisibility();
  const visible = isVisible ?? fromContext.isVisible;
  const scrolling = isScrolling ?? fromContext.isScrolling;
  const isFocused = fromContext.isFocused;

  const items = useMemo(() => {
    if (mediaIds.length) return mediaIds.map((mediaId) => ({ key: mediaId, uri: mediaThumbnailUrl(mediaId), mediaId }));
    return fallbackUrl ? [{ key: fallbackUrl, uri: fallbackUrl, mediaId: null as string | null }] : [];
  }, [fallbackUrl, mediaIds]);

  const [index, setIndex] = useState(0);
  const [appActive, setAppActive] = useState(() => AppState.currentState === 'active');
  const [reduceMotion, setReduceMotion] = useState(false);
  const fade = useRef(new Animated.Value(1)).current;

  // L'application passe en arriere-plan : plus aucune carte n'avance.
  useEffect(() => {
    const subscription = AppState.addEventListener('change', (state) => setAppActive(state === 'active'));
    return () => subscription.remove();
  }, []);

  // « Reduire les animations » peut etre bascule pendant que l'ecran est ouvert.
  useEffect(() => {
    let cancelled = false;
    void AccessibilityInfo.isReduceMotionEnabled().then((enabled) => {
      if (!cancelled) setReduceMotion(enabled);
    });
    const subscription = AccessibilityInfo.addEventListener('reduceMotionChanged', (enabled) => setReduceMotion(enabled));
    return () => {
      cancelled = true;
      subscription.remove();
    };
  }, []);

  // Une carte recyclee repart de sa couverture : sans cela elle garderait la page
  // du lieu precedent.
  const signature = items.map((item) => item.key).join('|');
  useEffect(() => {
    setIndex(0);
    fade.setValue(1);
  }, [fade, signature]);

  const running = shouldAutoplay({
    total: items.length,
    isVisible: visible,
    isFocused,
    appActive,
    isScrolling: scrolling,
    longPressing,
    reduceMotion,
  });

  useEffect(() => {
    if (!running) return;
    const timer = setInterval(() => {
      // Fondu sortant, changement de page, fondu entrant : rien ne glisse, donc
      // rien ne peut etre confondu avec un geste de la liste.
      Animated.timing(fade, { toValue: 0, duration: CARD_AUTOPLAY_FADE_MS / 2, useNativeDriver: true }).start(() => {
        setIndex((current) => nextCardIndex(current, items.length));
        Animated.timing(fade, { toValue: 1, duration: CARD_AUTOPLAY_FADE_MS / 2, useNativeDriver: true }).start();
      });
    }, CARD_AUTOPLAY_INTERVAL_MS);
    return () => clearInterval(timer);
  }, [fade, items.length, running]);

  // La page SUIVANTE seulement, et en vignette.
  useEffect(() => {
    if (!running) return;
    for (const next of cardPrefetchIndexes(index, items.length)) {
      const uri = items[next]?.uri;
      if (uri) void Image.prefetch(uri);
    }
  }, [index, items, running]);

  if (!items.length) {
    return (
      <View
        style={{ width, height, backgroundColor: colors.elevated, borderRadius }}
        className="items-center justify-center"
      >
        <Icon library="ionicons" name="location-outline" size={28} color={colors.textMuted} />
      </View>
    );
  }

  const current = items[Math.min(index, items.length - 1)];
  const isVideo = Boolean(current.mediaId && videoMediaIds?.includes(current.mediaId));
  const counter = cardCounterLabel(reduceMotion ? 0 : index, items.length);

  return (
    <View style={{ width, height, borderRadius, overflow: 'hidden', backgroundColor: colors.elevated }}>
      <Animated.View style={{ opacity: fade }}>
        <Image
          source={{ uri: current.uri }}
          recyclingKey={current.key}
          style={{ width, height }}
          contentFit="cover"
          cachePolicy="memory-disk"
          transition={0}
        />
      </Animated.View>
      {isVideo ? <VideoPlayBadge /> : null}
      {counter ? (
        <View className="absolute bottom-2 right-2 rounded-full bg-black/70 px-2 py-0.5" pointerEvents="none">
          <Text className="text-[11px] font-semibold text-white">{counter}</Text>
        </View>
      ) : null}
    </View>
  );
}
