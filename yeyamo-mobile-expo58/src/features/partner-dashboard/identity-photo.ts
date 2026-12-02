import * as ImagePicker from 'expo-image-picker';
import { manipulateAsync, SaveFormat } from 'expo-image-manipulator';
import { File } from 'expo-file-system';

/** Plus grand côté de la photo envoyée. Au-delà, le serveur n'y gagne rien. */
export const MAX_EDGE_PIXELS = 2000;
/** Qualité JPEG du réencodage. */
export const JPEG_QUALITY = 0.85;

export type PhotoSource = 'camera' | 'library';

export type PreparedPhoto = {
  outcome: 'ready';
  uri: string;
  contentType: 'image/jpeg';
  width: number;
  height: number;
};

export type PhotoOutcome =
  | PreparedPhoto
  | { outcome: 'cancelled' }
  | { outcome: 'permission-denied'; source: PhotoSource }
  | { outcome: 'failed' };

async function ensurePermission(source: PhotoSource): Promise<boolean> {
  const permission = source === 'camera'
    ? await ImagePicker.requestCameraPermissionsAsync()
    : await ImagePicker.requestMediaLibraryPermissionsAsync();
  return permission.granted;
}

/**
 * Prend ou choisit une photo, puis la réencode en JPEG, plus grand côté à
 * {@link MAX_EDGE_PIXELS}. Le réencodage reconstruit le fichier à partir des seuls
 * pixels : les métadonnées EXIF de l'original, dont la position GPS, ne sont pas
 * recopiées — `expo-image-manipulator` n'écrit que l'image.
 */
export async function captureIdentityPhoto(source: PhotoSource): Promise<PhotoOutcome> {
  if (!(await ensurePermission(source))) {
    return { outcome: 'permission-denied', source };
  }
  const options: ImagePicker.ImagePickerOptions = {
    mediaTypes: ['images'],
    allowsEditing: false,
    quality: 1,
    exif: false,
  };
  const result = source === 'camera'
    ? await ImagePicker.launchCameraAsync({ ...options, cameraType: ImagePicker.CameraType.back })
    : await ImagePicker.launchImageLibraryAsync({ ...options, allowsMultipleSelection: false });
  if (result.canceled || !result.assets.length) return { outcome: 'cancelled' };

  const asset = result.assets[0];
  try {
    const longest = Math.max(asset.width ?? 0, asset.height ?? 0);
    const actions = longest > MAX_EDGE_PIXELS
      ? [(asset.width ?? 0) >= (asset.height ?? 0)
          ? { resize: { width: MAX_EDGE_PIXELS } }
          : { resize: { height: MAX_EDGE_PIXELS } }]
      : [];
    const converted = await manipulateAsync(asset.uri, actions, {
      compress: JPEG_QUALITY,
      format: SaveFormat.JPEG,
    });
    if (converted.uri !== asset.uri) discard(asset.uri);
    return { outcome: 'ready', uri: converted.uri, contentType: 'image/jpeg', width: converted.width, height: converted.height };
  } catch {
    return { outcome: 'failed' };
  }
}

/**
 * Efface un fichier temporaire de l'appareil. Une pièce d'identité n'a pas à
 * survivre à son envoi dans le cache de l'application.
 */
export function discard(uri: string): void {
  if (!uri.startsWith('file:')) return;
  try {
    const file = new File(uri);
    if (file.exists) file.delete();
  } catch {
    // Le cache est nettoyé par le système : un échec ici ne doit rien interrompre.
  }
}
