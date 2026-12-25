import {
  MAX_VIDEO_DURATION_SECONDS,
  VIDEO_TOO_LONG_MESSAGE,
  videoDurationSeconds,
} from './video-compression';
import { MAX_VIDEO_UPLOAD_BYTES, isVideoAsset, type PickedMediaAsset } from './media.utils';

/**
 * Refuser une vidéo que le serveur refuserait (T2-D 4.1).
 *
 * <p><strong>Pourquoi cette règle vit ici.</strong> Elle était écrite dans
 * `(create)/publication.tsx`, avec sa propre constante `MAX_VIDEO_SECONDS = 60`
 * à côté de `MAX_VIDEO_DURATION_SECONDS`, qui dit la même chose. Depuis que la
 * couverture d'un événement accepte une vidéo, la même règle doit s'appliquer
 * aux deux écrans — et le cahier le demande explicitement : « mêmes limites de
 * durée, de taille et de formats que les publications ». Une règle recopiée est
 * une règle qui diverge.</p>
 *
 * <p><strong>Pourquoi côté client aussi.</strong> `videoMaxDuration` n'est honoré
 * que par la caméra ; une vidéo prise dans la galerie doit donc être vérifiée
 * après coup. Mieux vaut le dire au moment du choix que laisser téléverser
 * 80 Mo pour finir sur un 413 — sur un réseau mobile camerounais, cet envoi
 * raté coûte des minutes.</p>
 */

/** La durée maximale, la même que pour une publication. */
export const MAX_VIDEO_SECONDS = MAX_VIDEO_DURATION_SECONDS;

/** Le message de refus pour une vidéo trop lourde, avec son poids mesuré. */
export function videoTooHeavyMessage(bytes: number): string {
  const megabytes = Math.round(bytes / 1024 / 1024);
  return `Cette vidéo pèse ${megabytes} Mo. La limite est de ${MAX_VIDEO_UPLOAD_BYTES / 1024 / 1024} Mo.`;
}

/**
 * Le motif de refus d'une sélection, ou `null` si tout passe.
 *
 * <p>Pure : elle ne lit aucun fichier et ne touche à rien. Les durées absentes
 * ne sont pas un refus — iOS ne les donne pas toujours pour une vidéo de la
 * galerie —, et la compression vérifiera le poids final de toute façon.</p>
 */
export function rejectUnusableVideo(assets: PickedMediaAsset[]): string | null {
  for (const asset of assets) {
    if (!isVideoAsset(asset)) continue;
    const seconds = videoDurationSeconds(asset);
    if (seconds !== null && seconds > MAX_VIDEO_SECONDS) {
      // C3 M2.1. Le message exact de la consigne, suivi de la durée mesurée :
      // la règle d'abord, la raison du refus ensuite.
      return `${VIDEO_TOO_LONG_MESSAGE} Celle-ci en dure ${Math.round(seconds)}.`;
    }
    if (typeof asset.fileSize === 'number' && asset.fileSize > MAX_VIDEO_UPLOAD_BYTES) {
      return videoTooHeavyMessage(asset.fileSize);
    }
  }
  return null;
}
