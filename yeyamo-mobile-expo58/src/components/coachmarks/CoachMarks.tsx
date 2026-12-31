import { useCallback, useEffect, useState } from 'react';
import { Modal, Text, TouchableOpacity, useWindowDimensions, View } from 'react-native';
import Svg, { Path } from 'react-native-svg';
import Animated, {
  Easing,
  useAnimatedStyle,
  useSharedValue,
  withRepeat,
  withTiming,
} from 'react-native-reanimated';
import { Icon } from '@/components/ui/Icon';
import { useT } from '@/features/language/useT';
import { markCoachMarksSeen } from './storage';
import { SPOTLIGHT_RADIUS, bubbleTopFor, holeAround, rectFromMeasurement, veilWithHole } from './geometry';
import type { CoachMarksProps, TargetRect } from './types';

/**
 * Ce qu'on attend d'une cible : savoir se mesurer.
 *
 * <p>`CoachMarkStep.targetRef` est declaree `RefObject<View | null>`, comme
 * l'exige l'interface de C2 G1. Mais dans cette version de React Native, `View`
 * est le type du COMPOSANT, pas celui de l'element natif rendu -- l'instance,
 * elle, porte `measureInWindow`. Ce type local decrit donc ce qu'on utilise
 * vraiment, et la verification `typeof ... === 'function'` plus bas vaut aussi a
 * l'execution.</p>
 */
type Measurable = {
  measureInWindow?: (callback: (x: number, y: number, width: number, height: number) => void) => void;
};

/** Voile noir uni, 70 % d'opacite. Aucun degrade. */
const VEIL = 'rgba(0, 0, 0, 0.7)';
/** Un aller simple de la fleche, en millisecondes. */
const SWIPE_LOOP_MS = 1200;

/**
 * Les guides deja annonces, par cle de stockage (C3 M7).
 *
 * <p>Au niveau du MODULE, et non dans une reference de composant : Daryl a
 * mesure `COACHMARKS_SHOWN` quatre fois pour un seul affichage. Une reference
 * de composant repart a zero a chaque remontage -- et un ecran d'onglet se
 * remonte pour des raisons qui ne dependent pas de ce composant : hydratation
 * de la session, changement de theme, rechargement a chaud. Ici l'ensemble
 * survit aux remontages, donc la trace est emise une fois par guide et par
 * execution de l'application, quoi qu'il arrive au-dessus.</p>
 *
 * <p>Ce n'est pas la cle de persistance : celle-la vit dans le magasin securise
 * et decide si le guide s'affiche. Cet ensemble-ci ne gouverne que la trace.</p>
 */
const announcedKeys = new Set<string>();

/**
 * Le guide de premiere utilisation (C2 G1).
 *
 * <p>Rendu dans un `Modal` : c'est lui qui garantit que le fil ne recoit aucun
 * geste pendant le guide, et son `onRequestClose` fait du bouton retour Android
 * l'equivalent exact de « Passer ».</p>
 *
 * <p>Robustesse de la mesure : `measureInWindow` est asynchrone et peut ne jamais
 * rappeler, ou rendre des zeros si la cible n'est pas encore posee. Dans ces cas
 * le rectangle reste nul, et l'etape s'affiche en bulle centree sans decoupe --
 * jamais une exception, jamais un ecran vide.</p>
 */
export function CoachMarks({ storageKey, steps, visible, onFinish }: CoachMarksProps) {
  const t = useT();
  const { width, height } = useWindowDimensions();
  const [index, setIndex] = useState(0);
  const [rect, setRect] = useState<TargetRect | null>(null);

  const progress = useSharedValue(0);
  useEffect(() => {
    if (!visible) return;
    progress.value = 0;
    progress.value = withRepeat(
      withTiming(1, { duration: SWIPE_LOOP_MS, easing: Easing.inOut(Easing.quad) }),
      -1,
      false,
    );
  }, [progress, visible]);

  const arrowStyle = useAnimatedStyle(() => ({
    // De bas en haut : +40 px puis -40 px autour du centre.
    transform: [{ translateY: 40 - 80 * progress.value }],
    opacity: progress.value < 0.15
      ? progress.value / 0.15
      : progress.value > 0.85 ? (1 - progress.value) / 0.15 : 1,
  }));

  useEffect(() => {
    if (!visible || announcedKeys.has(storageKey)) return;
    announcedKeys.add(storageKey);
    // Aucune donnee personnelle : ni identifiant, ni contenu.
    if (__DEV__) console.info('COACHMARKS_SHOWN', JSON.stringify({ steps: steps.length }));
  }, [steps.length, storageKey, visible]);

  // La mesure est refaite a chaque etape : entre deux etapes, la cible a pu
  // bouger (clavier, rotation, panneau d'information qui grandit).
  useEffect(() => {
    if (!visible) return undefined;
    const step = steps[index];
    setRect(null);
    const node: Measurable | null | undefined = step?.variant === 'spotlight'
      ? (step.targetRef?.current as Measurable | null | undefined)
      : null;
    const measure = node?.measureInWindow;
    if (!node || typeof measure !== 'function') return undefined;
    let cancelled = false;
    try {
      measure.call(node, (x: number, y: number, measuredWidth: number, measuredHeight: number) => {
        if (cancelled) return;
        const measured = rectFromMeasurement(x, y, measuredWidth, measuredHeight);
        if (measured) setRect(measured);
      });
    } catch {
      // Bulle centree, sans decoupe.
    }
    return () => { cancelled = true; };
  }, [index, steps, visible]);

  const finish = useCallback((reason: 'completed' | 'skipped') => {
    if (__DEV__) console.info('COACHMARKS_FINISHED', JSON.stringify({ reason }));
    void markCoachMarksSeen(storageKey);
    onFinish(reason);
  }, [onFinish, storageKey]);

  if (!visible || steps.length === 0) return null;

  const step = steps[Math.min(index, steps.length - 1)];
  const isLast = index >= steps.length - 1;

  const hole = rect ? holeAround(rect) : null;
  const bubbleTop = bubbleTopFor(hole, height);

  return (
    <Modal visible transparent animationType="fade" onRequestClose={() => finish('skipped')} statusBarTranslucent>
      <View className="flex-1" accessibilityViewIsModal>
        {hole ? (
          <Svg width={width} height={height} style={{ position: 'absolute', left: 0, top: 0 }}>
            <Path d={veilWithHole(width, height, hole)} fill={VEIL} fillRule="evenodd" />
          </Svg>
        ) : (
          <View className="absolute inset-0" style={{ backgroundColor: VEIL }} />
        )}

        {hole ? (
          <View
            pointerEvents="none"
            style={{
              position: 'absolute',
              left: hole.x,
              top: hole.y,
              width: hole.width,
              height: hole.height,
              borderRadius: SPOTLIGHT_RADIUS,
              borderWidth: 2,
              borderColor: '#FFFFFF',
            }}
          />
        ) : null}

        {step.variant === 'gesture-swipe-up' ? (
          <View pointerEvents="none" className="absolute left-0 right-0 items-center" style={{ top: height / 2 - 28 }}>
            <Animated.View
              style={[
                {
                  width: 56,
                  height: 56,
                  borderRadius: 28,
                  alignItems: 'center',
                  justifyContent: 'center',
                  backgroundColor: 'rgba(255, 255, 255, 0.18)',
                  borderWidth: 2,
                  borderColor: '#FFFFFF',
                },
                arrowStyle,
              ]}
            >
              <Icon library="feather" name="arrow-up" size={26} color="#FFFFFF" />
            </Animated.View>
          </View>
        ) : null}

        <View
          className="absolute left-0 right-0 px-4"
          style={bubbleTop === null ? { top: height / 2 + 72 } : { top: bubbleTop }}
        >
          <View
            className="p-5"
            style={{ borderRadius: SPOTLIGHT_RADIUS, backgroundColor: '#FFFFFF' }}
          >
            <Text className="text-center text-base font-bold leading-6" style={{ color: '#111827' }}>
              {t(step.titleKey)}
            </Text>
            <Text className="mt-2 text-center text-xs" style={{ color: '#6B7280' }}>
              {`${index + 1} / ${steps.length}`}
            </Text>
            <View className="mt-5 flex-row gap-3">
              <TouchableOpacity
                onPress={() => finish('skipped')}
                className="flex-1 items-center justify-center"
                style={{ minHeight: 44, borderRadius: SPOTLIGHT_RADIUS, borderWidth: 1, borderColor: '#D1D5DB' }}
                accessibilityRole="button"
                accessibilityLabel={t('coachmarks.skip')}
              >
                <Text className="text-sm font-bold" style={{ color: '#374151' }}>{t('coachmarks.skip')}</Text>
              </TouchableOpacity>
              <TouchableOpacity
                onPress={() => (isLast ? finish('completed') : setIndex(index + 1))}
                className="flex-1 items-center justify-center"
                style={{ minHeight: 44, borderRadius: SPOTLIGHT_RADIUS, backgroundColor: '#EF4444' }}
                accessibilityRole="button"
                accessibilityLabel={isLast ? t('coachmarks.done') : t('coachmarks.next')}
              >
                <Text className="text-sm font-bold text-white">
                  {isLast ? t('coachmarks.done') : t('coachmarks.next')}
                </Text>
              </TouchableOpacity>
            </View>
          </View>
        </View>
      </View>
    </Modal>
  );
}
