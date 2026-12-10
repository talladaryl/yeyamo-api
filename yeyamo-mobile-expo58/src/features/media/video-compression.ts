import { TurboModuleRegistry } from 'react-native';
import { File } from 'expo-file-system';
import { traceMediaRuntime } from './media.runtime-trace';
import { isVideoAsset, type PickedMediaAsset } from './media.utils';

/** Duree maximale d'une video publiee. Au-dela, elle est refusee AVANT tout envoi. */
export const MAX_VIDEO_DURATION_SECONDS = 60;
/**
 * Poids maximal accepte APRES compression.
 *
 * <p>Le serveur en accepte 50 Mio (`media.upload.max-video-bytes`). La borne du
 * client est plus basse, et c'est voulu : sur un reseau mobile camerounais, un
 * envoi de 45 Mo s'est coupe trois fois de suite au bout de ~110 s
 * (ECONNABORTED), et chaque tentative ratee coute aussi cher a media-service
 * qu'une reussie. Mieux vaut le dire avant qu'apres.</p>
 */
export const MAX_COMPRESSED_VIDEO_BYTES = 30 * 1024 * 1024;
/** Plus grand cote de la video compressee : 720p, cote long 1280. */
export const VIDEO_MAX_EDGE_PIXELS = 1280;

export const VIDEO_TOO_LONG_MESSAGE = 'Les vidéos sont limitées à 60 secondes.';
export const VIDEO_TOO_HEAVY_MESSAGE =
  'Cette vidéo est trop lourde pour être envoyée (30 Mo au maximum après compression). Choisissez une vidéo plus courte.';

/**
 * Ce que ce module utilise de `react-native-compressor`.
 *
 * <p>Un type local plutot que celui du paquet : il documente la surface
 * exacte dont on depend, et il reste juste si le paquet est absent a
 * l'execution -- ce qui est le cas dans Expo Go.</p>
 */
type CompressorModule = {
  Video?: {
    compress?: (
      uri: string,
      options?: {
        compressionMethod?: 'auto' | 'manual';
        maxSize?: number;
        preserveMetadata?: boolean;
        stripAudio?: boolean;
      },
      onProgress?: (progress: number) => void,
    ) => Promise<string>;
  };
};

let cached: CompressorModule | null | undefined;
/** Le resultat de la detection, retenu pour toute la session. */
let nitroModulesPresent: boolean | undefined;

/**
 * Vrai quand le moteur natif NitroModules est present dans ce binaire.
 *
 * <p>C5 K7.3. `react-native-compressor` repose sur NitroModules, et son module
 * JavaScript cherche l'objet natif des son CHARGEMENT. Dans Expo Go cet objet
 * n'existe pas : la bibliotheque ecrivait alors une ERREUR rouge
 * (« Failed to get NitroModules: The native NitroModules Turbo/Native Module
 * could not be found ») a chaque envoi de video. Le `try/catch` autour du
 * `require` rattrapait bien l'exception, mais pas le message : il est ecrit par
 * la bibliotheque elle-meme, avant de lever.</p>
 *
 * <p>La seule facon de ne pas le voir est donc de ne PAS charger la
 * bibliotheque. `TurboModuleRegistry.get` rend `null` quand le module natif est
 * absent, sans lever et sans rien journaliser -- contrairement a
 * `getEnforcing`.</p>
 */
function hasNitroModules(): boolean {
  if (nitroModulesPresent !== undefined) return nitroModulesPresent;
  try {
    nitroModulesPresent = TurboModuleRegistry.get('NitroModules') != null;
  } catch {
    // Un registre indisponible se lit comme une absence : on ne chargera rien.
    nitroModulesPresent = false;
  }
  return nitroModulesPresent;
}

/**
 * Le module natif, ou `null` quand il n'est pas la.
 *
 * <p><strong>Dans Expo Go, il n'est pas la.</strong> Le client Expo embarque un
 * ensemble fixe de modules natifs ; `react-native-compressor` n'en fait pas
 * partie. La presence de NitroModules est verifiee AVANT tout chargement, une
 * seule fois par session, et le resultat est retenu : aucune erreur rouge, et
 * aucune tentative repetee. Dans un build ou le module existe, le chemin est
 * exactement celui d'avant -- `require`, puis verification de
 * `Video.compress`.</p>
 */
export function loadVideoCompressor(): CompressorModule | null {
  if (cached !== undefined) return cached;
  if (!hasNitroModules()) {
    cached = null;
    // Une seule trace par session : la detection est memorisee.
    traceMediaRuntime('MEDIA_VIDEO_COMPRESSOR_ABSENT', { reason: 'nitro-modules-absent' });
    return cached;
  }
  try {
    // eslint-disable-next-line @typescript-eslint/no-require-imports
    const module = require('react-native-compressor') as CompressorModule;
    cached = typeof module?.Video?.compress === 'function' ? module : null;
  } catch {
    cached = null;
  }
  return cached;
}

/** La duree de la video, en secondes, ou `null` si le selecteur ne l'a pas donnee. */
export function videoDurationSeconds(asset: PickedMediaAsset): number | null {
  // `expo-image-picker` rend `duration` en MILLISECONDES.
  const milliseconds = asset.duration;
  if (typeof milliseconds !== 'number' || !Number.isFinite(milliseconds) || milliseconds <= 0) return null;
  return milliseconds / 1000;
}

/** La taille du fichier local, en octets, ou `null` si elle n'est pas lisible. */
export function localFileBytes(uri: string): number | null {
  try {
    const size = new File(uri).size;
    return typeof size === 'number' && Number.isFinite(size) && size > 0 ? size : null;
  } catch {
    return null;
  }
}

/** Une limite franchie. Son message est deja ecrit pour la personne. */
export class VideoLimitError extends Error {
  readonly limit: 'duration' | 'size';
  constructor(limit: 'duration' | 'size', message: string) {
    super(message);
    this.name = 'VideoLimitError';
    this.limit = limit;
  }
}

/**
 * Refuse une video trop longue, AVANT toute compression et tout envoi.
 *
 * <p>Separe de la compression a dessein : l'ecran doit pouvoir le dire des le
 * choix du fichier, et non apres une minute de preparation.</p>
 */
export function assertVideoDuration(asset: PickedMediaAsset, flow = 'media'): void {
  if (!isVideoAsset(asset)) return;
  const seconds = videoDurationSeconds(asset);
  if (seconds === null || seconds <= MAX_VIDEO_DURATION_SECONDS) return;
  traceMediaRuntime('MEDIA_VIDEO_TOO_LONG', { flow, seconds: Math.round(seconds), limit: MAX_VIDEO_DURATION_SECONDS });
  throw new VideoLimitError('duration', VIDEO_TOO_LONG_MESSAGE);
}

/**
 * Compresse une video pour l'envoi : H.264, 720p au plus, son conserve.
 *
 * <p>`compressionMethod: 'auto'` laisse la bibliotheque choisir le debit selon la
 * source -- c'est le reglage recommande, et il evite de regrossir une video deja
 * legere. `preserveMetadata: false` retire les metadonnees de la source, position
 * GPS comprise : c'est la meme regle que pour les photos
 * (`shrinkImageForUpload`), et une video publiee ne doit pas dire ou elle a ete
 * tournee. `stripAudio` reste a `false` : le son fait partie de la video.</p>
 *
 * <p><strong>Ce qui se passe sans module natif</strong> (Expo Go) : la video part
 * telle quelle, et les deux limites restent appliquees. Une video de 45 Mo est
 * alors refusee avec un message, au lieu de se couper au bout de 110 secondes.</p>
 *
 * @throws VideoLimitError si la video depasse 60 s, ou 30 Mo apres compression.
 */
export async function compressVideoForUpload(
  asset: PickedMediaAsset,
  { flow = 'media', onProgress }: { flow?: string; onProgress?: (ratio: number) => void } = {},
): Promise<PickedMediaAsset> {
  if (!isVideoAsset(asset)) return asset;
  assertVideoDuration(asset, flow);

  const compressor = loadVideoCompressor();
  const sourceBytes = asset.fileSize ?? localFileBytes(asset.uri);

  if (!compressor?.Video?.compress) {
    traceMediaRuntime('MEDIA_VIDEO_COMPRESSION_UNAVAILABLE', {
      flow,
      reason: 'native-module-absent',
      sourceBytes: sourceBytes ?? null,
    });
    return withinSizeLimit(asset, sourceBytes, flow, false);
  }

  traceMediaRuntime('MEDIA_VIDEO_COMPRESSION_START', {
    flow,
    sourceBytes: sourceBytes ?? null,
    seconds: videoDurationSeconds(asset),
    maxEdge: VIDEO_MAX_EDGE_PIXELS,
  });
  let compressedUri: string;
  try {
    compressedUri = await compressor.Video.compress(
      asset.uri,
      {
        compressionMethod: 'auto',
        maxSize: VIDEO_MAX_EDGE_PIXELS,
        preserveMetadata: false,
        stripAudio: false,
      },
      (progress) => onProgress?.(Math.min(1, Math.max(0, progress))),
    );
  } catch (error) {
    // Une compression qui echoue ne doit jamais couter la publication : la video
    // d'origine part, si elle tient dans la limite.
    traceMediaRuntime('MEDIA_VIDEO_COMPRESSION_ERROR', {
      flow,
      errorType: error instanceof Error ? error.name : 'UnknownError',
      sourceBytes: sourceBytes ?? null,
    });
    return withinSizeLimit(asset, sourceBytes, flow, false);
  }

  const compressedBytes = localFileBytes(compressedUri);
  traceMediaRuntime('MEDIA_VIDEO_COMPRESSION_OK', {
    flow,
    sourceBytes: sourceBytes ?? null,
    compressedBytes: compressedBytes ?? null,
  });
  return withinSizeLimit({
    ...asset,
    uri: compressedUri,
    type: 'video',
    mimeType: 'video/mp4',
    fileName: null,
    fileSize: compressedBytes ?? undefined,
  }, compressedBytes, flow, true);
}

/**
 * Le dernier filtre avant l'envoi.
 *
 * <p>Une taille illisible n'est PAS un refus : le serveur borne deja a 50 Mio et
 * repondra 413. Refuser sur une mesure absente empecherait de publier une video
 * parfaitement valable.</p>
 */
function withinSizeLimit(
  asset: PickedMediaAsset,
  bytes: number | null | undefined,
  flow: string,
  compressed: boolean,
): PickedMediaAsset {
  if (typeof bytes === 'number' && bytes > MAX_COMPRESSED_VIDEO_BYTES) {
    traceMediaRuntime('MEDIA_VIDEO_TOO_HEAVY', {
      flow,
      bytes,
      limit: MAX_COMPRESSED_VIDEO_BYTES,
      compressed,
    });
    throw new VideoLimitError('size', VIDEO_TOO_HEAVY_MESSAGE);
  }
  return asset;
}
