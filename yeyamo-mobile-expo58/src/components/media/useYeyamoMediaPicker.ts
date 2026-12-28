import * as ImagePicker from 'expo-image-picker';
import { Camera } from 'expo-camera';
import type { PickedMediaAsset } from '@/features/media/media.utils';
import { traceMediaRuntime } from '@/features/media/media.runtime-trace';

type MediaPickerOptions = Omit<NonNullable<Parameters<typeof ImagePicker.launchImageLibraryAsync>[0]>, 'mediaTypes'> & {
  mediaTypes?: NonNullable<Parameters<typeof ImagePicker.launchImageLibraryAsync>[0]>['mediaTypes'];
};

export type YeyamoMediaPickResult =
  | { cancelled: true }
  | { cancelled: false; assets: PickedMediaAsset[] };

export class YeyamoMediaPickerError extends Error {
  constructor(
    public readonly code: 'MEDIA_LIBRARY_PERMISSION_DENIED' | 'CAMERA_PERMISSION_DENIED' | 'MICROPHONE_PERMISSION_DENIED' | 'MEDIA_PICKER_UNAVAILABLE',
    message: string,
  ) {
    super(message);
  }
}

/**
 * L'export vidéo imposé par la partie 5 : H.264, 1080p au plus.
 *
 * <p><strong>Pourquoi.</strong> Les iPhone filment en HEVC (H.265) par défaut
 * depuis iOS 11, et de nombreux téléphones Android ne savent pas le décoder. Une
 * vidéo HEVC s'affichait donc, chez une partie des gens, comme un rectangle noir —
 * sans erreur, sans message. Le serveur la refuse désormais
 * (`EVENT_VIDEO_CODEC_UNSUPPORTED`), mais un refus est un pis-aller : mieux vaut
 * que le fichier parte au bon format.</p>
 *
 * <p><strong>Pourquoi 1080p et pas `HighestQuality`.</strong> Les deux donnent du
 * H.264 avec de l'AAC. `HighestQuality` garde la résolution de l'appareil, donc
 * de la 4K sur un iPhone récent : quelques secondes suffisent alors à dépasser
 * 100 Mo. 1080p est amplement suffisant pour un écran de téléphone et tient dans
 * la limite.</p>
 *
 * <p><strong>iOS seulement.</strong> `videoExportPreset` est une option de
 * `UIImagePickerController` : Android l'ignore. Là-bas, le sélecteur rend le
 * fichier tel que la galerie le stocke — c'est-à-dire du H.264 dans l'immense
 * majorité des cas, les constructeurs Android n'ayant pas basculé en HEVC par
 * défaut. Le contrôle ffprobe du serveur reste donc le seul garde-fou commun aux
 * deux plateformes, et c'est pour cela qu'il existe.</p>
 */
const H264_EXPORT = ImagePicker.VideoExportPreset.H264_1920x1080;

/** Shared picker with distinct permission and picker-availability failures. */
export function useYeyamoMediaPicker() {
  const pickFromLibrary = async (options: MediaPickerOptions = {}): Promise<YeyamoMediaPickResult> => {
    const permission = await ImagePicker.requestMediaLibraryPermissionsAsync();
    if (!permission.granted) throw new YeyamoMediaPickerError(
      'MEDIA_LIBRARY_PERMISSION_DENIED',
      permission.canAskAgain
        ? 'Autorisez l’accès à votre galerie pour sélectionner un média.'
        : 'L’accès à votre galerie est désactivé. Autorisez-le dans les réglages de votre appareil.',
    );
    try {
      // L'export H.264 est pose ici, et non sur chaque appel : trois ecrans
      // ouvrent ce selecteur, et un oubli sur l'un d'eux serait invisible.
      // `options` passe APRES, pour qu'un appelant puisse encore le surcharger.
      const result = await ImagePicker.launchImageLibraryAsync({
        videoExportPreset: H264_EXPORT,
        ...options,
      });
      if (result.canceled) {
        traceMediaRuntime('PICK_CANCELLED', { source: 'library' });
        return { cancelled: true };
      }
      traceMediaRuntime('PICK', {
        source: 'library',
        assetCount: result.assets.length,
        mediaTypes: result.assets.map((asset) => asset.type ?? 'unknown'),
        mimeTypes: result.assets.map((asset) => asset.mimeType ?? 'unknown'),
      });
      return { cancelled: false, assets: result.assets };
    } catch {
      throw new YeyamoMediaPickerError('MEDIA_PICKER_UNAVAILABLE', 'Le sélecteur de médias ne peut pas être ouvert pour le moment.');
    }
  };

  const captureFromCamera = async (kind: 'photo' | 'video', options: NonNullable<Parameters<typeof ImagePicker.launchCameraAsync>[0]> = {}): Promise<YeyamoMediaPickResult> => {
    const permission = await ImagePicker.requestCameraPermissionsAsync();
    if (!permission.granted) throw new YeyamoMediaPickerError(
      'CAMERA_PERMISSION_DENIED',
      permission.canAskAgain
        ? 'Autorisez l’accès à l’appareil photo pour prendre une image.'
        : 'L’accès à l’appareil photo est désactivé. Autorisez-le dans les réglages de votre appareil.',
    );
    if (kind === 'video') {
      const microphone = await Camera.requestMicrophonePermissionsAsync();
      if (!microphone.granted) throw new YeyamoMediaPickerError(
        'MICROPHONE_PERMISSION_DENIED',
        microphone.canAskAgain
          ? 'Autorisez le microphone pour enregistrer le son de la vidéo.'
          : 'Le microphone est désactivé. Autorisez-le dans les réglages de votre appareil.',
      );
    }
    try {
      const result = await ImagePicker.launchCameraAsync({
        // Partie 5 : une vidéo filmée DANS l'application a le même problème de
        // codec qu'une vidéo choisie dans la galerie. Posé avant `options`, qui
        // peut donc le surcharger.
        videoExportPreset: H264_EXPORT,
        ...options,
        mediaTypes: kind === 'video' ? ['videos'] : ['images'],
        videoMaxDuration: kind === 'video' ? options.videoMaxDuration ?? 60 : undefined,
      });
      if (result.canceled) {
        traceMediaRuntime('PICK_CANCELLED', { source: 'camera' });
        return { cancelled: true };
      }
      traceMediaRuntime('PICK', {
        source: kind === 'video' ? 'camera-video' : 'camera-photo',
        assetCount: result.assets.length,
        mediaTypes: result.assets.map((asset) => asset.type ?? 'unknown'),
        mimeTypes: result.assets.map((asset) => asset.mimeType ?? 'unknown'),
      });
      return { cancelled: false, assets: result.assets };
    } catch {
      throw new YeyamoMediaPickerError('MEDIA_PICKER_UNAVAILABLE', 'L’appareil photo ne peut pas être ouvert pour le moment.');
    }
  };

  const takePhoto = (options: NonNullable<Parameters<typeof ImagePicker.launchCameraAsync>[0]> = {}) => captureFromCamera('photo', options);
  const takeVideo = (options: NonNullable<Parameters<typeof ImagePicker.launchCameraAsync>[0]> = {}) => captureFromCamera('video', options);

  return { pickFromLibrary, captureFromCamera, takePhoto, takeVideo };
}
