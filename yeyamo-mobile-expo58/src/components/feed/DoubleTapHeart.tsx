import { forwardRef, useCallback, useEffect, useImperativeHandle, useRef, useState } from 'react';
import { StyleSheet, View } from 'react-native';
import Animated, {
  runOnJS,
  useAnimatedStyle,
  useSharedValue,
  withDelay,
  withSequence,
  withTiming,
} from 'react-native-reanimated';
import { Icon } from '@/components/ui/Icon';

const HEART_SIZE = 96;
/** Same colour as the liked state of the action column's heart. */
const HEART_COLOR = '#EF4444';
const GROW_MS = 150;
const SETTLE_MS = 100;
const HOLD_MS = 300;
const FADE_MS = 250;
const RISE_DISTANCE = 40;

export interface DoubleTapHeartHandle {
  /** Spawns one heart centred on the given point, in media-area coordinates. */
  spawn: (x: number, y: number) => void;
}

type Burst = { id: number; x: number; y: number };

/**
 * Overlay that plays the double-tap heart.
 *
 * <p>It is a child component with its own state on purpose: the card calls
 * `spawn` through a ref, so neither the animation nor the list of live hearts
 * re-renders `VerticalFeedItem` — no `FEED_ITEM_RENDER` line is emitted by a
 * double tap on an already-liked post.</p>
 */
export const DoubleTapHeart = forwardRef<DoubleTapHeartHandle>(function DoubleTapHeart(_props, ref) {
  const [bursts, setBursts] = useState<Burst[]>([]);
  const nextId = useRef(0);

  useImperativeHandle(ref, () => ({
    spawn: (x: number, y: number) => {
      const id = nextId.current;
      nextId.current += 1;
      // Several quick double taps simply stack independent bursts.
      setBursts((current) => [...current, { id, x, y }]);
    },
  }), []);

  const remove = useCallback((id: number) => {
    setBursts((current) => current.filter((burst) => burst.id !== id));
  }, []);

  if (bursts.length === 0) return null;

  return (
    <View pointerEvents="none" style={StyleSheet.absoluteFill}>
      {bursts.map((burst) => (
        <HeartBurst key={burst.id} x={burst.x} y={burst.y} onDone={() => remove(burst.id)} />
      ))}
    </View>
  );
});

function HeartBurst({ x, y, onDone }: { x: number; y: number; onDone: () => void }) {
  const scale = useSharedValue(0);
  const opacity = useSharedValue(1);
  const rise = useSharedValue(0);
  const onDoneRef = useRef(onDone);
  onDoneRef.current = onDone;

  // Started from an effect, not from the render pass: a burst must be launched
  // exactly once, whatever React does with this element.
  useEffect(() => {
    const notify = () => onDoneRef.current();
    scale.set(withSequence(
      withTiming(1.2, { duration: GROW_MS }),
      withTiming(1, { duration: SETTLE_MS }),
    ));
    rise.set(withDelay(GROW_MS + SETTLE_MS + HOLD_MS, withTiming(-RISE_DISTANCE, { duration: FADE_MS })));
    opacity.set(withDelay(GROW_MS + SETTLE_MS + HOLD_MS, withTiming(0, { duration: FADE_MS }, (finished) => {
      'worklet';
      if (finished) runOnJS(notify)();
    })));
  }, [opacity, rise, scale]);

  const style = useAnimatedStyle(() => ({
    opacity: opacity.get(),
    transform: [{ translateY: rise.get() }, { scale: scale.get() }],
  }));

  return (
    <Animated.View
      pointerEvents="none"
      style={[
        { position: 'absolute', left: x - HEART_SIZE / 2, top: y - HEART_SIZE / 2 },
        style,
      ]}
    >
      <Icon library="ionicons" name="heart" size={HEART_SIZE} color={HEART_COLOR} />
    </Animated.View>
  );
}
