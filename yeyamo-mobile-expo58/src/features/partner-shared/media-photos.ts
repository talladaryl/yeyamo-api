import * as ImagePicker from 'expo-image-picker';
import { manipulateAsync, SaveFormat } from 'expo-image-manipulator';
import { apiGet } from '@/services/api/client';
import { uploadMedia } from '@/features/media/media.api';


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
