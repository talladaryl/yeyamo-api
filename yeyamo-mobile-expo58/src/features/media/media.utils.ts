import type * as ImagePicker from 'expo-image-picker';
import { manipulateAsync, SaveFormat } from 'expo-image-manipulator';
import { registerMediaFormData, traceMediaRuntime } from './media.runtime-trace';

/** Picker metadata kept through upload retries and local create drafts. */
export type PickedMediaAsset = {
  uri: string;
  type?: ImagePicker.ImagePickerAsset['type'];
  mimeType?: string | null;
  fileName?: string | null;
  width: number;
  height: number;
  duration?: number | null;
  fileSize?: number | null;
};

export const MAX_IMAGE_UPLOAD_BYTES = 10 * 1024 * 1024;
/**
 * 50 Mio, la borne du serveur depuis R1
 * (`spring.servlet.multipart.max-file-size` et `media.upload.max-video-bytes`).
 *
 * <p>Refuser ici évite de téléverser 80 Mo sur un réseau mobile pour recevoir un 413
 * à la fin : la personne attend longtemps, pour rien.</p>
 */
/**
 * Partie 5 : 100 Mo, contre 50 auparavant.
 *
 * <p>Le serveur accepte la meme valeur (`media.upload.max-video-bytes`) ET
 * Tomcat aussi (`spring.servlet.multipart.max-file-size`) : les trois doivent
 * bouger ensemble, sinon le refus arrive en 413 sans explication au lieu d'un
 * message lisible. C'est la limite de Tomcat qui est le vrai plafond.</p>
 */
export const MAX_VIDEO_UPLOAD_BYTES = 100 * 1024 * 1024;

/** Le plus grand côté d'une photo envoyée. Au-delà, elle est réduite. */
export const MAX_IMAGE_EDGE_PIXELS = 2048;

/** La qualité JPEG du réencodage. Même valeur que les photos de dossier partenaire. */
export const UPLOAD_JPEG_QUALITY = 0.85;

export type MediaFormDataFields = {
  usageType?: string;
  aggregateType?: string;
  aggregateId?: string;
  altText?: string;
};

const extensionByMime: Record<string, string> = {
  'image/jpeg': 'jpg', 'image/png': 'png', 'image/webp': 'webp', 'image/heic': 'heic', 'image/heif': 'heif',
  'video/mp4': 'mp4', 'video/webm': 'webm', 'video/quicktime': 'mov',
  'audio/mpeg': 'mp3', 'audio/ogg': 'ogg', 'audio/flac': 'flac',
  'audio/mp4': 'm4a', 'audio/x-m4a': 'm4a', 'audio/wav': 'wav',
  'audio/x-wav': 'wav', 'application/pdf': 'pdf',
};
const mimeByExtension: Record<string, string> = {
  jpg: 'image/jpeg', jpeg: 'image/jpeg', png: 'image/png', webp: 'image/webp', heic: 'image/heic', heif: 'image/heif',
  mp4: 'video/mp4', webm: 'video/webm', mov: 'video/quicktime',
  mp3: 'audio/mpeg', ogg: 'audio/ogg', flac: 'audio/flac', m4a: 'audio/mp4',
  wav: 'audio/wav', pdf: 'application/pdf',
};
const mimeAliases: Record<string, string> = {
  'image/jpg': 'image/jpeg',
  'image/x-heic': 'image/heic',
  'image/x-heif': 'image/heif',
  'video/x-m4v': 'video/mp4',
  'audio/m4a': 'audio/mp4',
};

function extensionFromName(name?: string | null) {
  const extension = name?.split('.').pop()?.trim().toLocaleLowerCase();
  return extension && /^[a-z0-9]+$/.test(extension) ? extension : undefined;
}

/** Keeps the picker MIME when present and only falls back from a known name/type. */
export function resolveMediaMimeType(asset: PickedMediaAsset): string {
  const declaredMime = asset.mimeType?.toLocaleLowerCase();
  const normalizedMime = declaredMime ? mimeAliases[declaredMime] ?? declaredMime : undefined;
  if (normalizedMime && extensionByMime[normalizedMime]) return normalizedMime;
  const namedExtension = extensionFromName(asset.fileName);
  if (namedExtension && mimeByExtension[namedExtension]) return mimeByExtension[namedExtension];
  return asset.type === 'video' ? 'video/mp4' : 'image/jpeg';
}

/** Produces a filename whose extension agrees with the MIME declared in multipart. */
export function resolveMediaFileName(asset: PickedMediaAsset, prefix = 'yeyamo-media', index = 0): string {
  const mimeType = resolveMediaMimeType(asset);
  const expectedExtension = extensionByMime[mimeType] ?? (asset.type === 'video' ? 'mp4' : 'jpg');
  const existingName = asset.fileName?.trim();
  const existingExtension = extensionFromName(existingName);
  if (existingName && existingExtension && mimeByExtension[existingExtension] === mimeType) {
    const safeName = existingName.replace(/[^a-zA-Z0-9._-]/g, '_').replace(/^\.+/, '');
    if (safeName) return safeName.slice(-180);
  }
  return `${prefix}-${index + 1}.${expectedExtension}`;
}

export function validateMediaAsset(asset: PickedMediaAsset): void {
  const mimeType = resolveMediaMimeType(asset);
  if (!extensionByMime[mimeType]) throw new Error(`Format de média non pris en charge (${mimeType}).`);
  const maximum = mimeType.startsWith('video/') ? MAX_VIDEO_UPLOAD_BYTES : MAX_IMAGE_UPLOAD_BYTES;
  if (typeof asset.fileSize === 'number' && asset.fileSize > maximum) {
    throw new Error(`Ce fichier dépasse la limite de ${maximum / 1024 / 1024} Mo. Choisissez un média plus léger.`);
  }
}

function isHeicOrHeif(asset: PickedMediaAsset): boolean {
  const mimeType = resolveMediaMimeType(asset);
  return mimeType === 'image/heic' || mimeType === 'image/heif';
}

/**
 * iOS may return HEIC/HEIF assets while the media service accepts JPEG/PNG/WebP.
 * The conversion is local, before multipart construction; no HEIC byte is sent to
 * the backend and the resulting file metadata matches its JPEG bytes.
 */
export async function normalizeImageForUpload(
  asset: PickedMediaAsset,
  prefix = 'yeyamo-media',
  index = 0,
): Promise<PickedMediaAsset> {
  if (!isHeicOrHeif(asset)) return asset;

  const sourceMimeType = resolveMediaMimeType(asset);
  traceMediaRuntime('MEDIA_SOURCE_DETECTED', {
    flow: prefix,
    sourceMimeType,
    sourceExtension: extensionFromName(asset.fileName) ?? 'unknown',
    conversionRequired: true,
  });
  try {
    traceMediaRuntime('MEDIA_CONVERSION_START', {
      flow: prefix,
      sourceMimeType,
      targetMimeType: 'image/jpeg',
      conversionPerformed: true,
    });
    const converted = await manipulateAsync(asset.uri, [], {
      compress: 0.92,
      format: SaveFormat.JPEG,
    });
    const normalized: PickedMediaAsset = {
      ...asset,
      uri: converted.uri,
      type: 'image',
      mimeType: 'image/jpeg',
      fileName: `${prefix}-${index + 1}.jpg`,
      width: converted.width,
      height: converted.height,
    };
    traceMediaRuntime('MEDIA_CONVERSION_SUCCESS', {
      flow: prefix,
      sourceMimeType,
      targetMimeType: 'image/jpeg',
      conversionPerformed: true,
    });
    return normalized;
  } catch (error) {
    traceMediaRuntime('MEDIA_CONVERSION_ERROR', {
      flow: prefix,
      sourceMimeType,
      errorType: error instanceof Error ? error.name : 'UnknownError',
    });
    throw new Error('Cette image HEIC ne peut pas être convertie en JPEG. Choisissez une autre image puis réessayez.');
  }
}

/**
 * Réduit une photo à {@link MAX_IMAGE_EDGE_PIXELS} sur son plus grand côté et la
 * réencode en JPEG {@link UPLOAD_JPEG_QUALITY}.
 *
 * <p>Trois effets, tous voulus :</p>
 * <ul>
 *   <li>le transfert raccourcit — une photo d'iPhone de 12 Mpx fait 3 à 5 Mo, sa
 *       version 2048 px en fait moins d'un ;</li>
 *   <li>media-service charge le fichier <strong>intégralement en tas</strong>
 *       (`MediaController.upload` → `file.getBytes()`), donc envoyer moins d'octets
 *       réduit directement sa pression mémoire ;</li>
 *   <li>le réencodage <strong>retire les métadonnées EXIF</strong>, position GPS
 *       comprise : `expo-image-manipulator` réécrit l'image à partir de ses pixels et
 *       ne recopie aucun en-tête. Une photo publiée ne doit pas dire où elle a été
 *       prise.</li>
 * </ul>
 *
 * <p>N'agit que sur les images. Une vidéo est rendue telle quelle : la réduire
 * demanderait un transcodage, que ce dépôt ne peut pas faire sans dépendance
 * nouvelle.</p>
 *
 * <p>En cas d'échec, l'asset d'origine est rendu : perdre la réduction est préférable
 * à perdre la publication.</p>
 */
export async function shrinkImageForUpload(
  asset: PickedMediaAsset,
  flow = 'media',
): Promise<PickedMediaAsset> {
  if (asset.type === 'video' || resolveMediaMimeType(asset).startsWith('video/')) return asset;

  const longestEdge = Math.max(asset.width ?? 0, asset.height ?? 0);
  const portrait = (asset.height ?? 0) > (asset.width ?? 0);
  // Les dimensions sont parfois absentes (0) : on réencode tout de même, pour
  // l'EXIF et pour la qualité, mais sans redimensionner à l'aveugle.
  const actions = longestEdge > MAX_IMAGE_EDGE_PIXELS
    ? [portrait
      ? { resize: { height: MAX_IMAGE_EDGE_PIXELS } }
      : { resize: { width: MAX_IMAGE_EDGE_PIXELS } }]
    : [];

  try {
    const shrunk = await manipulateAsync(asset.uri, actions, {
      compress: UPLOAD_JPEG_QUALITY,
      format: SaveFormat.JPEG,
    });
    traceMediaRuntime('MEDIA_SHRINK_OK', {
      flow,
      sourceWidth: asset.width ?? null,
      sourceHeight: asset.height ?? null,
      width: shrunk.width,
      height: shrunk.height,
      resized: actions.length > 0,
    });
    return {
      ...asset,
      uri: shrunk.uri,
      type: 'image',
      mimeType: 'image/jpeg',
      width: shrunk.width,
      height: shrunk.height,
      // La taille d'origine ne décrit plus ce fichier : la laisser ferait
      // échouer `validateMediaAsset` sur une image désormais bien plus légère.
      fileSize: undefined,
    };
  } catch (error) {
    traceMediaRuntime('MEDIA_SHRINK_ERROR', {
      flow,
      errorType: error instanceof Error ? error.name : 'UnknownError',
    });
    return asset;
  }
}

export async function toMediaFormData(asset: PickedMediaAsset, prefix?: string, index?: number, fields: MediaFormDataFields = {}): Promise<FormData> {
  const flow = prefix ?? 'media';
  traceMediaRuntime('MEDIA_PICKED', {
    flow,
    mediaType: asset.type ?? 'unknown',
    extension: extensionFromName(asset.fileName) ?? 'unknown',
    declaredMime: asset.mimeType ?? 'unknown',
    size: asset.fileSize ?? null,
  });
  traceMediaRuntime('MEDIA_VALIDATION_START', { flow, declaredMime: asset.mimeType ?? 'unknown' });
  try {
    validateMediaAsset(asset);
  } catch (error) {
    traceMediaRuntime('MEDIA_UPLOAD_ERROR', {
      flow,
      stage: 'MEDIA_VALIDATION_START',
      mediaType: asset.type ?? 'unknown',
      extension: extensionFromName(asset.fileName) ?? 'unknown',
      declaredMime: asset.mimeType ?? 'unknown',
      normalizedMime: resolveMediaMimeType(asset),
      size: asset.fileSize ?? null,
      message: error instanceof Error ? error.message : 'Validation failed',
    });
    throw error;
  }
  traceMediaRuntime('MEDIA_VALIDATION_OK', { flow, normalizedMime: resolveMediaMimeType(asset) });
  traceMediaRuntime('MEDIA_NORMALIZATION_START', { flow, declaredMime: asset.mimeType ?? 'unknown' });
  const normalizedAsset = await normalizeImageForUpload(asset, flow, index ?? 0);
  const mimeType = resolveMediaMimeType(normalizedAsset);
  const fileName = resolveMediaFileName(normalizedAsset, prefix, index);
  traceMediaRuntime('MEDIA_NORMALIZATION_OK', {
    flow,
    mediaType: normalizedAsset.type ?? 'unknown',
    mimeType,
    hasFileSize: typeof normalizedAsset.fileSize === 'number',
    conversionPerformed: normalizedAsset !== asset,
  });
  const formData = new FormData();
  formData.append('file', { uri: normalizedAsset.uri, name: fileName, type: mimeType } as unknown as Blob);
  if (fields.usageType) formData.append('usageType', fields.usageType);
  if (fields.aggregateType) formData.append('aggregateType', fields.aggregateType);
  if (fields.aggregateId) formData.append('aggregateId', fields.aggregateId);
  if (fields.altText) formData.append('altText', fields.altText);
  registerMediaFormData(formData, flow, mimeType, {
    mediaType: normalizedAsset.type ?? (mimeType.startsWith('video/') ? 'video' : 'image'),
    fileSize: normalizedAsset.fileSize,
    declaredMime: asset.mimeType,
    extension: extensionFromName(normalizedAsset.fileName) ?? extensionFromName(fileName) ?? 'unknown',
  });
  return formData;
}

export function isVideoAsset(asset: PickedMediaAsset): boolean {
  return asset.type === 'video' || resolveMediaMimeType(asset).startsWith('video/');
}
