import type { TargetRect } from './types';

/** Marge autour de la cible, et rayon de la decoupe (C2 G1 : 8 px, rayon 12). */
export const SPOTLIGHT_PADDING = 8;
export const SPOTLIGHT_RADIUS = 12;
/** Place reservee a la bulle pour choisir dessus ou dessous. */
export const BUBBLE_ESTIMATE = 180;
export const SCREEN_GUTTER = 16;

/**
 * Le rectangle retenu a partir d'une mesure, ou `null`.
 *
 * <p>`measureInWindow` peut rendre des zeros, des `NaN` ou des valeurs negatives
 * quand la cible n'est pas encore posee, ou qu'elle est hors de l'arbre. Dans ce
 * cas l'etape s'affiche en bulle centree, sans decoupe : c'est la regle « une
 * mesure nulle ne plante pas » de C2 G1. Cette fonction est le seul endroit ou
 * cette decision est prise.</p>
 */
export function rectFromMeasurement(
  x: unknown, y: unknown, width: unknown, height: unknown,
): TargetRect | null {
  const values = [x, y, width, height];
  if (!values.every((value) => typeof value === 'number' && Number.isFinite(value))) return null;
  const [left, top, measuredWidth, measuredHeight] = values as number[];
  if (measuredWidth <= 0 || measuredHeight <= 0) return null;
  return { x: left, y: top, width: measuredWidth, height: measuredHeight };
}

/** La decoupe : la cible, elargie de la marge, sans sortir de l'ecran par le haut. */
export function holeAround(rect: TargetRect): TargetRect {
  return {
    x: Math.max(0, rect.x - SPOTLIGHT_PADDING),
    y: Math.max(0, rect.y - SPOTLIGHT_PADDING),
    width: rect.width + SPOTLIGHT_PADDING * 2,
    height: rect.height + SPOTLIGHT_PADDING * 2,
  };
}

/**
 * Le haut de la bulle : dessous la cible si la place y est, dessus sinon, et
 * jamais hors de l'ecran. `null` quand il n'y a pas de cible -- la bulle est alors
 * centree par l'appelant.
 */
export function bubbleTopFor(hole: TargetRect | null, screenHeight: number): number | null {
  if (!hole) return null;
  const below = hole.y + hole.height + BUBBLE_ESTIMATE < screenHeight;
  if (below) {
    return Math.min(hole.y + hole.height + 12, Math.max(SCREEN_GUTTER, screenHeight - BUBBLE_ESTIMATE - SCREEN_GUTTER));
  }
  return Math.max(SCREEN_GUTTER, hole.y - BUBBLE_ESTIMATE - 12);
}

/**
 * Le voile plein ecran, perce d'un rectangle a coins arrondis.
 *
 * <p>Deux sous-chemins et `fillRule="evenodd"` : le premier couvre l'ecran, le
 * second retire la cible. Une decoupe par quatre rectangles laisserait les coins
 * carres ; ici le rayon est reellement {@link SPOTLIGHT_RADIUS}, clampe pour une
 * cible plus petite que deux fois le rayon.</p>
 */
export function veilWithHole(width: number, height: number, hole: TargetRect): string {
  const r = Math.max(0, Math.min(SPOTLIGHT_RADIUS, hole.width / 2, hole.height / 2));
  const { x, y } = hole;
  const right = x + hole.width;
  const bottom = y + hole.height;
  const screen = `M0 0 H${width} V${height} H0 Z`;
  const cut = [
    `M${x + r} ${y}`,
    `H${right - r}`,
    `A${r} ${r} 0 0 1 ${right} ${y + r}`,
    `V${bottom - r}`,
    `A${r} ${r} 0 0 1 ${right - r} ${bottom}`,
    `H${x + r}`,
    `A${r} ${r} 0 0 1 ${x} ${bottom - r}`,
    `V${y + r}`,
    `A${r} ${r} 0 0 1 ${x + r} ${y}`,
    'Z',
  ].join(' ');
  return `${screen} ${cut}`;
}
