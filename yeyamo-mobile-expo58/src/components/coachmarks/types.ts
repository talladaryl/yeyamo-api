import type { View } from 'react-native';

/**
 * Une etape du guide de premiere utilisation (C2 G1).
 *
 * <p>`targetRef` est facultative : une etape `gesture-swipe-up` n'a pas de cible,
 * elle s'anime au centre de l'ecran. Une etape `spotlight` en a une, mais une
 * mesure manquante ou nulle ne doit pas l'empecher de s'afficher -- la bulle est
 * alors centree, sans decoupe.</p>
 */
export interface CoachMarkStep {
  id: string;
  titleKey: string;
  targetRef?: React.RefObject<View | null>;
  variant: 'gesture-swipe-up' | 'spotlight';
}

export interface CoachMarksProps {
  storageKey: string;
  steps: CoachMarkStep[];
  visible: boolean;
  onFinish: (reason: 'completed' | 'skipped') => void;
}

/** Le rectangle mesure d'une cible, en coordonnees de fenetre. */
export interface TargetRect {
  x: number;
  y: number;
  width: number;
  height: number;
}
