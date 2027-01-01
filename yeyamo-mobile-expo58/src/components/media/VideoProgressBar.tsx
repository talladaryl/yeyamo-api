import { useTypedT } from '@/features/language/useT';
import { useCallback, useEffect, useRef, useState } from 'react';
import { Text, View } from 'react-native';
import { Gesture, GestureDetector } from 'react-native-gesture-handler';
import Animated, { useAnimatedStyle, useSharedValue } from 'react-native-reanimated';
import type { VideoPlayer } from 'expo-video';

/** Interval requested from expo-video while the bar is mounted (seconds). */
const TIME_UPDATE_INTERVAL = 0.25;
/** Maximum rate at which a drag writes `player.currentTime` (milliseconds). */
const SEEK_THROTTLE_MS = 100;
const TRACK_HEIGHT = 3;
const TRACK_HEIGHT_DRAGGING = 6;
/** Comfortable touch target; the painted line stays 3 px (6 px while dragging). */
const HIT_HEIGHT = 24;
const TRACK_COLOR = 'rgba(255, 255, 255, 0.25)';
const FILL_COLOR = 'rgba(255, 255, 255, 0.9)';
const LABEL_BACKGROUND = 'rgba(0, 0, 0, 0.55)';

function formatTime(seconds: number): string {
  const safe = Number.isFinite(seconds) && seconds > 0 ? Math.floor(seconds) : 0;
  const minutes = Math.floor(safe / 60);
  return `${minutes}:${String(safe % 60).padStart(2, '0')}`;
}

export interface VideoProgressBarProps {
  player: VideoPlayer;
  /** Largeur de la zone media, dont la barre deduit la position du doigt. */
  width: number;
  /**
   * Distance entre le bas de la zone media et le **bord bas** de la barre.
   *
   * <p>Dans le Feed, c'est exactement le bord haut de la barre de navigation
   * ({@code tabBarMetrics().top}) : la ligne de progression se pose dessus,
   * sans recouvrement ni interstice.</p>
   */
  bottomInset: number;
  /**
   * Marges laterales, pour que la barre ait la meme largeur que la barre de
   * navigation.
   *
   * <p>Zero par defaut : un appelant qui n'a pas de barre de navigation garde
   * une ligne pleine largeur. Aujourd'hui le seul appelant qui demande une
   * barre de progression est {@code VerticalFeedItem}, monte dans
   * {@code (tabs)/index.tsx}, donc toujours avec une barre de navigation ; les
   * deux autres montages de {@code MediaCarousel} — {@code (post)/[id].tsx} et
   * {@code VideoCard} — ne passent pas {@code progressBarBottomInset} et
   * n'affichent donc pas de barre. Ce repli existe pour eux.</p>
   */
  insetLeft?: number;
  insetRight?: number;
}

/**
 * Progress line of the active video, and the only component that reacts to
 * playback.
 *
 * <p>Playback position is written into a Reanimated shared value from the
 * `timeUpdate` listener, never into React state: four events per second would
 * otherwise re-render a card tree. React state here changes only when the
 * duration becomes known and while the viewer is dragging — both deliberate,
 * rare transitions. The card itself emits no `FEED_ITEM_RENDER` during
 * playback.</p>
 */
export function VideoProgressBar({
  player,
  width,
  bottomInset,
  insetLeft = 0,
  insetRight = 0,
}: VideoProgressBarProps) {
  const translate = useTypedT();
  const progress = useSharedValue(0);
  const [hasDuration, setHasDuration] = useState(false);
  const [isDragging, setIsDragging] = useState(false);
  const [dragLabel, setDragLabel] = useState('0:00 / 0:00');
  const durationRef = useRef(0);
  const lastSeekAtRef = useRef(0);
  const wasPlayingRef = useRef(false);
  // Read by the `timeUpdate` listener, which must not be re-created on a drag.
  const isDraggingRef = useRef(false);
  isDraggingRef.current = isDragging;

  useEffect(() => {
    player.timeUpdateEventInterval = TIME_UPDATE_INTERVAL;
    const subscription = player.addListener('timeUpdate', (payload) => {
      const duration = player.duration;
      if (duration > 0 && durationRef.current !== duration) {
        durationRef.current = duration;
        setHasDuration(true);
      }
      if (durationRef.current <= 0) return;
      // A drag owns the needle until it is released.
      if (isDraggingRef.current) return;
      progress.set(Math.min(1, Math.max(0, payload.currentTime / durationRef.current)));
    });
    return () => {
      subscription.remove();
      try {
        // The player may already be released when the page unmounts.
        player.timeUpdateEventInterval = 0;
      } catch {
        // Nothing to restore on a released player.
      }
    };
  }, [player, progress]);

  const seekToRatio = useCallback((ratio: number, force: boolean) => {
    const duration = durationRef.current;
    if (duration <= 0) return;
    const now = Date.now();
    if (!force && now - lastSeekAtRef.current < SEEK_THROTTLE_MS) return;
    lastSeekAtRef.current = now;
    player.currentTime = Math.min(duration, Math.max(0, ratio * duration));
  }, [player]);

  const beginDrag = useCallback(() => {
    wasPlayingRef.current = player.playing;
    if (wasPlayingRef.current) player.pause();
    setIsDragging(true);
  }, [player]);

  const updateLabel = useCallback((ratio: number) => {
    setDragLabel(`${formatTime(ratio * durationRef.current)} / ${formatTime(durationRef.current)}`);
  }, []);

  const moveDrag = useCallback((ratio: number) => {
    const clamped = Math.min(1, Math.max(0, ratio));
    // The needle follows the finger through the shared value, with no React
    // render at all. The label and the seek share the 100 ms budget, so a drag
    // re-renders this component about ten times a second instead of sixty.
    progress.set(clamped);
    const now = Date.now();
    if (now - lastSeekAtRef.current < SEEK_THROTTLE_MS) return;
    lastSeekAtRef.current = now;
    updateLabel(clamped);
    seekToRatio(clamped, true);
  }, [progress, seekToRatio, updateLabel]);

  const endDrag = useCallback((ratio: number) => {
    const clamped = Math.min(1, Math.max(0, ratio));
    progress.set(clamped);
    updateLabel(clamped);
    seekToRatio(clamped, true);
    setIsDragging(false);
    if (wasPlayingRef.current) player.play();
  }, [player, progress, seekToRatio, updateLabel]);

  // `runOnJS(true)` because every callback touches React state and the player.
  // The X/Y thresholds hand a vertical swipe back to the Feed and a horizontal
  // one to the carousel until the drag is unambiguous.
  // La largeur touchable est celle de la barre, pas celle de l'ecran : le
  // ratio doit etre calcule sur elle, sinon la position du doigt est decalee
  // d'exactement la marge laterale.
  const trackWidth = Math.max(1, width - insetLeft - insetRight);
  const panGesture = Gesture.Pan()
    .activeOffsetX([-8, 8])
    .failOffsetY([-12, 12])
    .runOnJS(true)
    .onStart((event) => {
      beginDrag();
      moveDrag(event.x / trackWidth);
    })
    .onUpdate((event) => moveDrag(event.x / trackWidth))
    .onEnd((event) => endDrag(event.x / trackWidth))
    .onFinalize(() => setIsDragging(false));

  const fillStyle = useAnimatedStyle(() => ({ width: `${progress.get() * 100}%` }));

  // Nothing meaningful to show for a stream whose duration is still unknown.
  if (!hasDuration) return null;

  const trackHeight = isDragging ? TRACK_HEIGHT_DRAGGING : TRACK_HEIGHT;

  return (
    // `justifyContent: 'flex-end'` et `bottom` sur le bord bas : la zone
    // touchable de 24 px et l'epaississement a 6 px se developpent vers le
    // haut, donc entierement au-dessus de la barre de navigation. Rien de
    // touchable ne passe sous elle.
    <View
      style={{ position: 'absolute', left: insetLeft, right: insetRight, bottom: bottomInset, height: HIT_HEIGHT, justifyContent: 'flex-end' }}
      pointerEvents="box-none"
    >
      {isDragging ? (
        <View className="absolute left-0 right-0 items-center" style={{ bottom: HIT_HEIGHT }}>
          <View className="rounded-xl px-3 py-1.5" style={{ backgroundColor: LABEL_BACKGROUND }}>
            <Text
              className="text-xs font-semibold text-white"
              style={{ fontVariant: ['tabular-nums'] }}
              accessibilityLabel={translate('media.playbackPosition', { time: dragLabel })}
            >{dragLabel}</Text>
          </View>
        </View>
      ) : null}

      <GestureDetector gesture={panGesture}>
        <View style={{ height: HIT_HEIGHT, justifyContent: 'flex-end' }}>
          <View style={{ height: trackHeight, backgroundColor: TRACK_COLOR }}>
            <Animated.View style={[{ height: trackHeight, backgroundColor: FILL_COLOR }, fillStyle]} />
          </View>
        </View>
      </GestureDetector>
    </View>
  );
}
