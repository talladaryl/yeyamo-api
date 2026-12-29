import { apiClient, apiGet } from '@/services/api/client';
import { absoluteApiUrl, mediaContentUrl } from '@/services/api/contracts';
import type { EntityId, MediaAttachment } from '@/types/api.types';
import { mediaTraceForFormData, registerCreatedMedia, traceMediaRuntime } from './media.runtime-trace';
import { toMediaFormData, type PickedMediaAsset } from './media.utils';

export interface MediaUploadAsset {
  uri: string;
  name?: string | null;
  mimeType?: string | null;
  type?: string | null;
}

export interface MediaUploadResponse {
  id: string;
  mediaId?: string;
  type?: string;
  contentType?: string;
  contentUrl?: string;
  [key: string]: unknown;
}

interface BackendMediaMetadata {
  id: string;
  type: 'IMAGE' | 'VIDEO';
  contentUrl?: string | null;
  thumbnailUrl?: string | null;
  width?: number | null;
  height?: number | null;
  durationMs?: number | null;
}

function mapMediaAttachment(media: BackendMediaMetadata): MediaAttachment {
  return {
    id: media.id,
    url: absoluteApiUrl(media.contentUrl) ?? mediaContentUrl(media.id),
    thumbnail_url: absoluteApiUrl(media.thumbnailUrl) ?? null,
    type: media.type === 'VIDEO' ? 'video' : 'image',
    width: media.width ?? 0,
    height: media.height ?? 0,
    duration_seconds: media.durationMs == null ? null : Math.max(0, Math.round(media.durationMs / 1000)),
  };
}

/** Resolves real media metadata for consumers whose parent DTO only exposes mediaIds. */
export async function getMediaAttachment(mediaId: EntityId): Promise<MediaAttachment> {
  const media = await apiGet<BackendMediaMetadata>(`/media/${mediaId}`);
  return mapMediaAttachment(media);
}

/** Feed uses one request instead of fetching each card's media metadata. */
/** La borne de `GET /media/batch` : `MEDIA_BATCH_LIMIT` au-dela de 50 identifiants. */
const MEDIA_BATCH_SIZE = 50;

export async function getMediaAttachments(mediaIds: EntityId[]): Promise<Map<string, MediaAttachment>> {
  const ids = [...new Set(mediaIds.map(String).filter(Boolean))];
  if (!ids.length) return new Map();
  // C3 M4. Par LOTS, au lieu de tronquer.
  //
  // `.slice(0, 50)` jetait silencieusement tout ce qui depassait : un profil de
  // plus de cinquante medias voyait ses cases suivantes sans vignette, sans
  // erreur et sans trace. Le serveur borne a 50 par requete
  // (`MediaController.batchMetadata` -> `MEDIA_BATCH_LIMIT`), pas au total.
  const batches: string[][] = [];
  for (let index = 0; index < ids.length; index += MEDIA_BATCH_SIZE) {
    batches.push(ids.slice(index, index + MEDIA_BATCH_SIZE));
  }
  const results = await Promise.allSettled(batches.map((batch) =>
    apiGet<BackendMediaMetadata[]>(`/media/batch?${batch.map((id) => `ids=${encodeURIComponent(id)}`).join('&')}`)));
  const resolved = new Map<string, MediaAttachment>();
  results.forEach((result) => {
    if (result.status !== 'fulfilled') return;
    result.value.forEach((item) => resolved.set(String(item.id), mapMediaAttachment(item)));
  });
  return resolved;
}

/** Uploads a real local asset. No optimistic success is returned. */
export async function uploadMedia(
  asset: MediaUploadAsset,
  options: {
    usageType?: string;
    aggregateType?: string;
    aggregateId?: string;
    altText?: string;
    /**
     * F2.1 : la progression et l'annulation, pour une vidéo d'événement.
     *
     * <p>Elles existaient déjà dans `uploadMediaFormData` depuis la partie 5,
     * mais `uploadMedia` ne les transmettait pas : un appelant qui passait par
     * elle n'avait ni barre de progression ni bouton d'annulation. Les deux sont
     * facultatives, donc aucun appelant existant ne change de comportement.</p>
     */
    onProgress?: (ratio: number) => void;
    signal?: AbortSignal;
    /**
     * La taille du fichier, en octets, quand l'appelant la connait (F2.1).
     *
     * <p><strong>Pourquoi l'appelant et pas ce module.</strong> La mesurer ici
     * demanderait `localFileBytes`, qui vit dans `video-compression` -- lequel
     * importe `TurboModuleRegistry` de `react-native`. Or `media.api` est charge
     * par le harnais de test, qui tourne sous Node : importer `react-native`
     * depuis ici faisait planter trois harnais sur
     * `SyntaxError: Unexpected token 'typeof'`, le source de React Native etant
     * type en Flow. La dependance reste donc du cote de l'appelant.</p>
     */
    byteSize?: number | null;
  } = {},
): Promise<MediaUploadResponse> {
  const flow = options.usageType?.startsWith('ARTWORK_') ? 'artwork' : options.usageType ? 'culture' : 'generic-media';
  const pickedAsset = {
    uri: asset.uri,
    type: asset.type === 'video' ? 'video' : 'image',
    mimeType: asset.mimeType,
    fileName: asset.name,
    width: 0,
    height: 0,
  } satisfies PickedMediaAsset;
  const form = await toMediaFormData(pickedAsset, flow, 0, options);
  // The extended endpoint requires a usageType. General uploads (profile,
  // public creation flows) use the canonical endpoint instead. Do not set
  // Content-Type manually: React Native supplies the multipart boundary.
  const endpoint = options.usageType ? '/media/culture' : '/media';
  /*
   * F2.1. Le délai suit la TAILLE pour une vidéo : `mediaUploadTimeoutMs` rend
   * 90 s pour une taille inconnue et jusqu'à 300 s au-delà. Le passer ici évite
   * qu'une vidéo de 60 s soit coupée par le délai des images.
   */
  const timeoutMs = asset.type === 'video'
    ? mediaUploadTimeoutMs(options.byteSize ?? null)
    : undefined;
  return uploadMediaFormData(form, endpoint, options.onProgress, timeoutMs, options.signal);
}

/**
 * One canonical FormData transport for every public creation flow. The form
 * carries its original flow context from `toMediaFormData`, so Story, Place
 * and Outing traces cannot be mislabeled as a post upload.
 */
/** Ce que le client attend d'un envoi de media. */
export const MEDIA_UPLOAD_TIMEOUT_MS = 90_000;

/** Les bornes du delai d'un envoi de video (C3 M2.2). */
export const VIDEO_UPLOAD_TIMEOUT_BASE_MS = 60_000;
export const VIDEO_UPLOAD_TIMEOUT_PER_MB_MS = 10_000;
export const VIDEO_UPLOAD_TIMEOUT_MAX_MS = 300_000;

/**
 * Le delai d'un envoi, calcule sur la taille du fichier (C3 M2.2).
 *
 * <p>Les 90 secondes fixes etaient la cause mesuree des trois ECONNABORTED de
 * Daryl : une video de 45 Mo sur un reseau mobile ne tient pas dedans, quel que
 * soit l'etat du serveur. 60 secondes de base plus 10 secondes par megaoctet
 * donnent 510 secondes pour 45 Mo, plafonnees a 300 -- soit 150 kio/s au pire, ce
 * qu'un reseau mobile utilisable depasse toujours.</p>
 *
 * <p>Taille inconnue : on garde les 90 secondes d'avant, et non le plafond. Un
 * delai de cinq minutes sur une requete qui n'aboutira pas fait attendre pour
 * rien.</p>
 */
export function mediaUploadTimeoutMs(bytes?: number | null): number {
  if (typeof bytes !== 'number' || !Number.isFinite(bytes) || bytes <= 0) return MEDIA_UPLOAD_TIMEOUT_MS;
  const megabytes = bytes / (1024 * 1024);
  const computed = VIDEO_UPLOAD_TIMEOUT_BASE_MS + Math.ceil(megabytes) * VIDEO_UPLOAD_TIMEOUT_PER_MB_MS;
  return Math.min(VIDEO_UPLOAD_TIMEOUT_MAX_MS, Math.max(MEDIA_UPLOAD_TIMEOUT_MS, computed));
}

/**
 * Partie 5 — l'annulation d'un téléversement.
 *
 * <p>La progression existait déjà ; l'annulation, non. Sur un réseau mobile
 * camerounais, une vidéo de 100 Mo prend plusieurs minutes : ne pas pouvoir
 * l'interrompre oblige à tuer l'application, et la requête continue alors de
 * consommer le forfait jusqu'au bout.</p>
 *
 * <p>`AbortSignal` est ce qu'Axios attend ; `AbortController.abort()` chez
 * l'appelant suffit. L'erreur qui en résulte porte le code `ERR_CANCELED`, que
 * `uploadWasCancelled` reconnaît — il ne faut pas l'afficher comme une panne,
 * puisque c'est la personne qui a demandé l'arrêt.</p>
 *
 * <p><strong>Pas de reprise après échec.</strong> Il faut le dire plutôt que de
 * le laisser croire : ce chemin est un seul `POST` multipart vers media-service,
 * sans découpage en morceaux ni en-tête `Range`. Une coupure à 80 % repart donc de
 * zéro. Une vraie reprise demanderait un envoi en plusieurs parties côté serveur
 * (R2 le sait faire) et un suivi de session — ce n'est pas en place, et je ne
 * l'invente pas.</p>
 */
export function uploadWasCancelled(error: unknown): boolean {
  if (!error || typeof error !== 'object') return false;
  const code = (error as { code?: unknown }).code;
  const name = (error as { name?: unknown }).name;
  return code === 'ERR_CANCELED' || name === 'CanceledError' || name === 'AbortError';
}

export async function uploadMediaFormData(
  form: FormData,
  endpoint = '/media',
  onProgress?: (ratio: number) => void,
  timeoutMs?: number,
  signal?: AbortSignal,
): Promise<MediaUploadResponse> {
  const context = mediaTraceForFormData(form);
  const flow = context?.flow ?? 'generic-media';
  traceMediaRuntime('MEDIA_UPLOAD_START', {
    traceId: context?.id ?? null,
    flow,
    method: 'POST',
    url: endpoint,
    mimeType: context?.mimeType ?? 'unknown',
    mediaType: context?.mediaType ?? 'unknown',
    fileSizeBucket: context?.fileSizeBucket ?? 'unknown',
  });
  try {
    // Do not provide Content-Type: React Native assigns the multipart
    // boundary. The client transform preserves FormData before Axios defaults.
    const { data } = await apiClient.post<MediaUploadResponse>(endpoint, form, {
      timeout: timeoutMs ?? MEDIA_UPLOAD_TIMEOUT_MS,
      // Partie 5 : l'annulation. Sans ce signal, un envoi lance va jusqu'au bout
      // meme si la personne a quitte l'ecran.
      signal,
      // La progression du televersement. `total` est absent quand la taille du
      // corps n'est pas connue : on n'invente alors aucun pourcentage.
      onUploadProgress: onProgress
        ? (event) => {
          if (!event.total) return;
          onProgress(Math.min(1, event.loaded / event.total));
        }
        : undefined,
    });
    traceMediaRuntime('MEDIA_UPLOAD_HTTP_RESULT', { traceId: context?.id ?? null, flow, method: 'POST', url: endpoint, httpStatus: 201 });
    traceMediaRuntime('MEDIA_CREATED', { traceId: context?.id ?? null, flow, mediaId: String(data.id) });
    registerCreatedMedia(String(data.id), context);
    if (data.processingStatus || data.thumbnailStatus) {
      traceMediaRuntime('MEDIA_PROCESSING_STATUS', {
        traceId: context?.id ?? null,
        flow,
        processingStatus: data.processingStatus ?? null,
        thumbnailStatus: data.thumbnailStatus ?? null,
      });
    }
    return data;
  } catch (error) {
    const normalized = error as { status?: number; code?: string; message?: string };
    traceMediaRuntime('MEDIA_UPLOAD_ERROR', {
      flow,
      traceId: context?.id ?? null,
      stage: 'MEDIA_UPLOAD_START',
      method: 'POST',
      url: endpoint,
      mimeType: context?.mimeType ?? 'unknown',
      declaredMime: context?.declaredMime ?? 'unknown',
      normalizedMime: context?.mimeType ?? 'unknown',
      extension: context?.extension ?? 'unknown',
      mediaType: context?.mediaType ?? 'unknown',
      fileSizeBucket: context?.fileSizeBucket ?? 'unknown',
      status: normalized.status ?? null,
      serverCode: normalized.code ?? null,
      serverMessage: normalized.status ? normalized.message ?? null : null,
      transportError: normalized.status ? null : normalized.code ?? (error instanceof Error ? error.name : 'UnknownError'),
      timeout: normalized.code === 'ECONNABORTED' || /timeout/i.test(normalized.message ?? ''),
    });
    throw error;
  }
}
