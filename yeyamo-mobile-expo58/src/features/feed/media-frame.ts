/**
 * Le cadre d'un média dans le fil (T2-D 3.2, règle R-a3).
 *
 * <p><strong>Ce qui n'allait pas.</strong> Le détail d'une publication imposait
 * `width * 1.25`, soit 4:5 à tout le monde : un panorama y perdait son sujet et
 * une photo très haute était coupée.</p>
 *
 * <p><strong>La règle.</strong> Le ratio affiché est le ratio RÉEL, borné entre
 * 9:16 et 1,91:1, et la hauteur est plafonnée à 75 % de la hauteur visible. Hors
 * de ces bornes, le média est affiché en ENTIER dans le cadre borné, sur un fond
 * plat uni : jamais de déformation, jamais de recadrage, ni dégradé ni flou.</p>
 *
 * <p><strong>Où elle s'applique.</strong> Le détail d'une publication et la
 * couverture d'un événement. Le FIL, lui, reste en plein écran par décision de
 * Daryl : la phase 3.3 l'avait fait passer en hauteur variable, et l'affichage
 * d'avant a été rétabli à l'identique. La règle n'est pas annulée pour autant --
 * les dimensions réelles mesurées par media-service (orientation EXIF, ffprobe)
 * restent acquises, et c'est elles que cette fonction lit.</p>
 *
 * <p><strong>Pourquoi une fonction pure.</strong> Elle est la seule source de la
 * décision et se teste sans rendre quoi que ce soit : bornes, plafond,
 * dimensions absentes, valeurs absurdes.</p>
 *
 * <p><strong>Aucun saut de mise en page.</strong> Le cadre se calcule sur les
 * dimensions que le SERVEUR a rendues, disponibles avant le premier rendu
 * (`MediaAttachment.width/height`, issues de media-service). Il ne dépend jamais
 * de la mesure de l'image chargée : c'est cette mesure tardive qui ferait sauter
 * la liste.</p>
 */

/** Le portrait le plus haut qu'on affiche : 9:16. */
export const MIN_ASPECT_RATIO = 9 / 16;

/** Le paysage le plus large qu'on affiche : 1,91:1. */
export const MAX_ASPECT_RATIO = 1.91;

/** Le repli quand les dimensions sont inconnues ou absurdes : 4:5. */
export const FALLBACK_ASPECT_RATIO = 4 / 5;

/** La part de la hauteur visible qu'un média ne dépasse jamais. */
export const MAX_HEIGHT_SHARE = 0.75;

/**
 * Au-delà, la valeur ne vient pas d'un appareil réel.
 *
 * <p>Un capteur de téléphone plafonne autour de 12 000 pixels de côté ; une
 * valeur plus grande est une donnée abîmée, et la traiter comme une dimension
 * donnerait un cadre absurde.</p>
 */
export const MAX_CREDIBLE_DIMENSION = 20000;

export interface MediaFrameInput {
  /** Largeur rendue par media-service, après orientation EXIF. */
  width?: number | null;
  /** Hauteur rendue par media-service, après orientation EXIF. */
  height?: number | null;
  /** La largeur disponible : celle de l'écran moins les marges du fil. */
  frameWidth: number;
  /** La hauteur visible du fil, dont le plafond est une part. */
  visibleHeight: number;
}

export interface MediaFrame {
  /** La largeur du cadre, en points. */
  width: number;
  /** La hauteur du cadre, en points. */
  height: number;
  /** Le ratio effectivement appliqué au cadre. */
  aspectRatio: number;
  /**
   * Si le média doit être affiché en ENTIER dans le cadre, sur fond plat.
   *
   * <p>Vrai dès que le ratio réel sort des bornes ou que le plafond de hauteur a
   * joué : dans les deux cas, remplir le cadre reviendrait à recadrer.</p>
   */
  contain: boolean;
  /** Vrai quand les dimensions étaient inconnues ou non crédibles. */
  fallback: boolean;
}

/** Si cette paire de dimensions est utilisable. */
export function hasUsableDimensions(width?: number | null, height?: number | null): boolean {
  return isCredible(width) && isCredible(height);
}

function isCredible(value?: number | null): value is number {
  return typeof value === 'number'
    && Number.isFinite(value)
    && value > 0
    && value <= MAX_CREDIBLE_DIMENSION;
}

/**
 * Le cadre à poser autour de ce média.
 *
 * <p>Ne lève jamais : une entrée abîmée rend le repli 4:5, parce qu'un fil doit
 * s'afficher même quand une ligne de la base est fausse.</p>
 */
export function mediaFrame({ width, height, frameWidth, visibleHeight }: MediaFrameInput): MediaFrame {
  const availableWidth = isCredible(frameWidth) ? frameWidth : 0;
  const ceiling = isCredible(visibleHeight) ? visibleHeight * MAX_HEIGHT_SHARE : Number.POSITIVE_INFINITY;

  const usable = hasUsableDimensions(width, height);
  const realRatio = usable ? (width as number) / (height as number) : FALLBACK_ASPECT_RATIO;
  const boundedRatio = Math.min(MAX_ASPECT_RATIO, Math.max(MIN_ASPECT_RATIO, realRatio));

  // Hors des bornes : le média ne remplit pas le cadre, il s'y pose en entier.
  let contain = usable && Math.abs(boundedRatio - realRatio) > 1e-9;

  let frameHeight = availableWidth / boundedRatio;
  let appliedRatio = boundedRatio;
  if (frameHeight > ceiling) {
    // Le plafond élargit le cadre : remplir reviendrait à recadrer.
    frameHeight = ceiling;
    appliedRatio = availableWidth / frameHeight;
    contain = true;
  }

  return {
    width: Math.round(availableWidth),
    height: Math.round(frameHeight),
    aspectRatio: appliedRatio,
    contain,
    fallback: !usable,
  };
}
