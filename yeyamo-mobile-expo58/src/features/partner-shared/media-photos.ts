import * as ImagePicker from 'expo-image-picker';
import { manipulateAsync, SaveFormat } from 'expo-image-manipulator';
import { apiGet } from '@/services/api/client';
import { uploadMedia } from '@/features/media/media.api';
import type { PickedMediaAsset } from '@/features/media/media.utils';
import { MAX_VIDEO_SECONDS, rejectUnusableVideo } from '@/features/media/video-limits';
import { localFileBytes } from '@/features/media/video-compression';


/** Plus grand côté envoyé pour une photo de partenaire. */
export const MAX_EDGE_PIXELS = 1600;
/**
 * Nombre maximal d'images d'une galerie de partenaire.
 *
 * <p>Même borne pour un événement et pour une offre, et les deux serveurs l'imposent :
 * `EventRequest.mediaIds` et `bookable_offer_media.position` s'arrêtent à cinq.</p>
 */
export const MEDIA_MAXIMUM = 5;
/** Qualité JPEG du réencodage. */
export const JPEG_QUALITY = 0.85;

export type PhotoSource = 'camera' | 'library';

/** Une photo de la galerie en cours de composition. */
export interface EventPhoto {
  /** Identifiant du média chez media-service, une fois l'envoi terminé. */
  mediaId: string | null;
  /** Aperçu local, affiché pendant l'envoi puis conservé pour la vignette. */
  uri: string;
  state: 'uploading' | 'ready' | 'failed';
}

/**
 * `MediaResponse` de media-service, réduit à ce qui décide de l'utilisabilité.
 *
 * <p>`status` vaut `PROCESSING`, `READY`, `FAILED` ou `DELETED` (`MediaStatus`).
 * Depuis le palier 0, event-service **refuse** une image qui n'est pas `READY`
 * (`EVENT_MEDIA_INVALID`) : le mobile doit donc attendre cet état avant d'ajouter
 * l'identifiant à `mediaIds`.</p>
 */
interface MediaStatusResponse {
  id: string;
  status: 'PROCESSING' | 'READY' | 'FAILED' | 'DELETED';
  type?: string;
}

/** Combien de fois relire l'état d'un média, et à quel rythme. */
const READY_POLL_ATTEMPTS = 6;
const READY_POLL_DELAY_MS = 800;

async function ensurePermission(source: PhotoSource): Promise<boolean> {
  const permission = source === 'camera'
    ? await ImagePicker.requestCameraPermissionsAsync()
    : await ImagePicker.requestMediaLibraryPermissionsAsync();
  return permission.granted;
}

/**
 * Choisit des photos, de la galerie (sélection multiple) ou de l'appareil photo.
 *
 * @returns les URI locaux choisis, au plus `remaining`. Un tableau vide signifie que
 *     la personne a annulé ou refusé l'accès — l'appelant le dit à l'écran.
 */
export async function pickEventPhotos(source: PhotoSource, remaining: number): Promise<string[]> {
  if (remaining <= 0 || !(await ensurePermission(source))) return [];
  const options: ImagePicker.ImagePickerOptions = {
    mediaTypes: ['images'],
    allowsEditing: false,
    quality: 1,
    exif: false,
  };
  const result = source === 'camera'
    ? await ImagePicker.launchCameraAsync({ ...options, cameraType: ImagePicker.CameraType.back })
    : await ImagePicker.launchImageLibraryAsync({
      ...options,
      allowsMultipleSelection: true,
      selectionLimit: Math.min(remaining, MEDIA_MAXIMUM),
    });
  if (result.canceled) return [];
  return result.assets.slice(0, remaining).map((asset) => asset.uri);
}

/** Réencode en JPEG, plus grand côté à 1600 px. */
export async function prepareEventPhoto(uri: string): Promise<{ uri: string; width: number; height: number }> {
  const resized = await manipulateAsync(uri, [{ resize: { width: MAX_EDGE_PIXELS } }], {
    compress: JPEG_QUALITY,
    format: SaveFormat.JPEG,
  });
  return { uri: resized.uri, width: resized.width, height: resized.height };
}

/**
 * Envoie une photo et ne rend son identifiant que **prête à l'emploi**.
 *
 * <p>La réponse de l'envoi (`MediaResponse`) porte déjà `status` : dans media-service,
 * la vignette est fabriquée dans la même requête, donc une image est normalement
 * `READY` au retour. Quand elle ne l'est pas, l'état est relu sur
 * `GET /api/v1/media/{id}` quelques fois avant d'abandonner — plutôt que d'envoyer à
 * event-service un identifiant qu'il refuserait par `EVENT_MEDIA_INVALID`.</p>
 *
 * @throws si la photo n'atteint pas `READY` : l'appelant marque la vignette en échec
 *     et propose de réessayer.
 */
export async function uploadEventPhoto(localUri: string): Promise<string> {
  const prepared = await prepareEventPhoto(localUri);
  const uploaded = await uploadMedia({ uri: prepared.uri, mimeType: 'image/jpeg', type: 'image' });
  const mediaId = String(uploaded.id);
  const status = typeof uploaded.status === 'string' ? uploaded.status : null;
  if (status === 'READY') return mediaId;
  if (await waitUntilReady(mediaId)) return mediaId;
  throw new Error('Cette photo n’a pas pu être préparée. Réessayez de l’ajouter.');
}

async function waitUntilReady(mediaId: string): Promise<boolean> {
  for (let attempt = 0; attempt < READY_POLL_ATTEMPTS; attempt += 1) {
    await new Promise((resolve) => setTimeout(resolve, READY_POLL_DELAY_MS));
    try {
      const media = await apiGet<MediaStatusResponse>(`/media/${mediaId}`);
      if (media.status === 'READY') return true;
      if (media.status === 'FAILED' || media.status === 'DELETED') return false;
    } catch {
      // Une lecture qui echoue n'est pas une preuve d'echec : on reessaie.
    }
  }
  return false;
}

/** Les identifiants prêts, dans l'ordre affiché : position 0 = couverture. */
export function readyMediaIds(photos: readonly EventPhoto[]): string[] {
  return photos
    .filter((photo): photo is EventPhoto & { mediaId: string } => photo.state === 'ready' && Boolean(photo.mediaId))
    .map((photo) => photo.mediaId);
}

/** Déplace une photo d'un cran, pour choisir la couverture. */
export function movePhoto(photos: readonly EventPhoto[], index: number, direction: -1 | 1): EventPhoto[] {
  const target = index + direction;
  if (index < 0 || index >= photos.length || target < 0 || target >= photos.length) return [...photos];
  const next = [...photos];
  [next[index], next[target]] = [next[target], next[index]];
  return next;
}

/**
 * Une galerie de partenaire : soit des IMAGES, soit UNE vidéo (F2.1).
 *
 * <p><strong>Pourquoi exclusif.</strong> `EventRequest.mediaIds` est une liste
 * ordonnée dont la position 0 est la couverture, et la page d'un événement pose
 * son cadre sur le PREMIER média. Mêler une vidéo et des photos obligerait à
 * décider laquelle commande le cadre, et à gérer un carrousel qui démarre une
 * lecture au premier glissement. Une vidéo se suffit : c'est elle que la page
 * montre, et elle s'y lit.</p>
 */
export type EventMediaKind = 'images' | 'video';

/** Ce qu'un choix rend : des URI locaux et leur nature. */
export interface PickedEventMedia {
  kind: EventMediaKind;
  /** Les URI locaux choisis. Un seul élément pour une vidéo. */
  uris: string[];
}

/**
 * Les fonctions du sélecteur partagé, passées par l'écran.
 *
 * <p>`useYeyamoMediaPicker` est un crochet : il ne peut pas être appelé depuis une
 * fonction ordinaire. L'écran l'appelle et passe ses deux fonctions ici, ce qui
 * garde UN SEUL chemin de sélection pour toute l'application — donc un seul
 * endroit où l'export H.264 est posé.</p>
 */
export interface MediaPickerFunctions {
  pickFromLibrary: (options?: Record<string, unknown>) => Promise<
    { cancelled: true } | { cancelled: false; assets: PickedMediaAsset[] }>;
  captureFromCamera: (kind: 'photo' | 'video', options?: Record<string, unknown>) => Promise<
    { cancelled: true } | { cancelled: false; assets: PickedMediaAsset[] }>;
}

/**
 * Choisit des photos OU une vidéo pour un événement (F2.1).
 *
 * <p><strong>Le défaut fermé (preuve P7).</strong> `pickEventPhotos` figeait
 * `mediaTypes: ['images']` : aucune vidéo ne pouvait être choisie pour un
 * événement de partenaire, et l'écran disait « ajoutez une image ». Aucune ligne
 * `VIDEO_METADATA_SCRUBBED` n'est jamais apparue dans les journaux de
 * media-service, pour cette raison exacte — aucune vidéo n'y est jamais
 * parvenue.</p>
 *
 * <p>Il contournait aussi `useYeyamoMediaPicker`, donc l'export H.264 de la
 * partie 5 ne s'appliquait pas : une vidéo d'iPhone serait partie en HEVC, que
 * le serveur refuse désormais.</p>
 *
 * <p><strong>La durée est vérifiée deux fois.</strong> `videoMaxDuration` est
 * honoré par la galerie sur Android ; sur iOS il ne l'est pas, et c'est
 * `rejectUnusableVideo` qui tranche après coup. Le serveur reste le dernier
 * garde-fou, par ffprobe.</p>
 *
 * @param picker les fonctions de `useYeyamoMediaPicker`
 * @param source la galerie ou l'appareil photo
 * @param kind des images, ou une vidéo
 * @param remaining combien d'images peuvent encore être ajoutées
 * @returns `null` si la personne a annulé ; sinon les URI et leur nature
 * @throws Error avec un message affichable si la vidéo dépasse les limites
 */
export async function pickEventMedia(
  picker: MediaPickerFunctions,
  source: PhotoSource,
  kind: EventMediaKind,
  remaining: number,
): Promise<PickedEventMedia | null> {
  if (kind === 'images' && remaining <= 0) return null;

  const options: Record<string, unknown> = kind === 'video'
    ? {
      mediaTypes: ['videos'],
      allowsEditing: false,
      quality: 1,
      videoMaxDuration: MAX_VIDEO_SECONDS,
    }
    : {
      mediaTypes: ['images'],
      allowsEditing: false,
      quality: 1,
      exif: false,
      ...(source === 'library'
        ? { allowsMultipleSelection: true, selectionLimit: Math.min(remaining, MEDIA_MAXIMUM) }
        : {}),
    };

  const result = source === 'camera'
    ? await picker.captureFromCamera(kind === 'video' ? 'video' : 'photo', options)
    : await picker.pickFromLibrary(options);

  if (result.cancelled) return null;
  const assets = result.assets ?? [];
  if (assets.length === 0) return null;

  if (kind === 'video') {
    // Une seule vidéo, et elle doit tenir dans les limites annoncées.
    const refusal = rejectUnusableVideo(assets.slice(0, 1));
    if (refusal) throw new Error(refusal);
    return { kind: 'video', uris: [assets[0].uri] };
  }
  return { kind: 'images', uris: assets.slice(0, remaining).map((asset) => asset.uri) };
}

/**
 * Envoie UNE vidéo d'événement et ne rend son identifiant que prête à l'emploi.
 *
 * <p>Même contrat que `uploadEventPhoto` : l'identifiant n'est rendu qu'à l'état
 * `READY`, parce qu'event-service refuse tout autre état
 * (`EVENT_MEDIA_INVALID`). Pour une vidéo, media-service fabrique la vignette
 * hors requête depuis R1 (`media.video.async-thumbnail`) : l'attente est donc la
 * règle et non l'exception.</p>
 *
 * <p>La vidéo n'est PAS réencodée ici. L'export H.264 est déjà posé par le
 * sélecteur, et un second passage par ffmpeg côté téléphone coûterait une minute
 * pour rien. Le serveur retire les métadonnées, et refuse l'envoi s'il n'y
 * parvient pas (F2.3).</p>
 *
 * @param onProgress reçoit la fraction envoyée, de 0 à 1
 * @param signal permet d'annuler l'envoi
 */
export async function uploadEventVideo(
  localUri: string,
  options?: { onProgress?: (fraction: number) => void; signal?: AbortSignal },
): Promise<string> {
  const uploaded = await uploadMedia(
    { uri: localUri, mimeType: 'video/mp4', type: 'video' },
    {
      onProgress: options?.onProgress,
      signal: options?.signal,
      // La taille decide du delai : `media.api` ne peut pas la mesurer elle-meme
      // sans importer `react-native`, ce que le harnais ne sait pas charger.
      byteSize: localFileBytes(localUri),
    },
  );
  const mediaId = String(uploaded.id);
  const status = typeof uploaded.status === 'string' ? uploaded.status : null;
  if (status === 'READY') return mediaId;
  if (await waitUntilReady(mediaId)) return mediaId;
  throw new Error('Cette vidéo n’a pas pu être préparée. Réessayez de l’ajouter.');
}
