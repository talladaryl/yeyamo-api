import { useMemo, useState } from 'react';
import { ActivityIndicator, Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { useYeyamoMediaPicker, YeyamoMediaPickerError } from '@/components/media/useYeyamoMediaPicker';
import { uploadPhotosInPairs } from '@/features/partner-shared/media-photos';
import { mediaThumbnailUrl } from '@/services/api/contracts';
import { useThemeStore } from '@/features/theme/theme.store';
import { useTypedT as useT } from '@/features/language/useT';

/** Une couverture et quatre autres : la même borne que le serveur (P2 a). */
export const MAX_PLACE_PHOTOS = 5;

/** Le message exact que la consigne demande quand la couverture manque. */
/*
 * T2c. Ce n'est plus un MESSAGE, c'est une CLE. Trois ecrans l'importaient :
 * laisser le francais ici aurait fige leur traduction avec elle.
 */
export const PLACE_COVER_REQUIRED_KEY = 'places.addCoverPhoto';

/**
 * Les photos d'un lieu : choisir, réordonner, supprimer (P2 a, c et e).
 *
 * <p><strong>Pourquoi un composant partagé.</strong> Deux écrans en ont besoin —
 * l'étape « Photos » de la création et l'écran « Modifier les photos » d'un lieu
 * déjà publié. Les six lieux en ligne n'ont aucune image : le second est le seul
 * chemin qui leur en donne.</p>
 *
 * <p><strong>Le téléversement passe par le chemin existant de media-service</strong>
 * (`uploadMedia`), le même que les événements et les offres : type réel contrôlé
 * côté serveur, métadonnées retirées, orientation appliquée. Rien n'est
 * réimplémenté ici.</p>
 *
 * <p><strong>Réordonner sans nouvelle dépendance.</strong> Pas de glisser-déposer :
 * il faudrait une bibliothèque de gestes, et la consigne interdit toute nouvelle
 * dépendance. Deux boutons par photo — reculer, avancer — font le même travail,
 * sont annonçables par un lecteur d'écran, et ne dépendent d'aucune précision du
 * doigt. Un bouton « Mettre en couverture » amène directement en tête.</p>
 *
 * <p><strong>Design.</strong> Fonds plats pris dans les jetons du thème, rayon 12
 * au minimum, icônes Ionicons comme le reste des cartes, aucun dégradé, aucun
 * emoji.</p>
 */
export function PlacePhotosEditor({
  mediaIds,
  onChange,
  disabled = false,
}: {
  mediaIds: string[];
  onChange: (next: string[]) => void;
  disabled?: boolean;
}) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  const { pickFromLibrary, captureFromCamera } = useYeyamoMediaPicker();
  const [isUploading, setIsUploading] = useState(false);
  /** La progression de chaque photo, par URI locale, de 0 a 1 (G2.1). */
  const [progress, setProgress] = useState<Record<string, number>>({});

  /**
   * Combien de photos sont parties, et combien sont terminees (G2.1).
   *
   * <p>Derive de `progress` : une photo compte pour terminee a 1. C'est ce que
   * la personne veut savoir -- « trois sur cinq » --, pas le detail octet par
   * octet.</p>
   */
  const pending = useMemo(() => {
    const ratios = Object.values(progress);
    return { total: ratios.length, done: ratios.filter((ratio) => ratio >= 1).length };
  }, [progress]);
  const remaining = MAX_PLACE_PHOTOS - mediaIds.length;

  /**
   * Ajoute des photos — G2.1, LA correction de la lenteur.
   *
   * <p><strong>Ce que la recette a mesuré.</strong> De 26 à 89 secondes par
   * photo, et une coupure `ERR_NETWORK` (R18, R22, R24), contre 6 à 10 secondes
   * sur le parcours événement. Deux causes, cumulées.</p>
   *
   * <p><strong>Première cause : l'image partait BRUTE.</strong> Cet écran passait
   * `asset.uri` directement à `uploadMedia`, sans la moindre préparation. Un HEIC
   * d'iPhone converti en JPEG pleine taille, c'est plusieurs mégaoctets ; le
   * parcours événement, lui, passe par `prepareEventPhoto`, qui réduit à 1600 px
   * et compresse à 0,85. Les photos passent désormais par le MÊME préparateur —
   * `uploadEventPhoto` —, pas par une copie de sa logique : une règle recopiée
   * est une règle qui diverge.</p>
   *
   * <p><strong>Seconde cause : les envois étaient en SÉRIE.</strong> Une boucle
   * `for` avec un `await` : cinq photos prenaient la somme de leurs temps. Elles
   * partent maintenant deux par deux ({@code uploadPhotosInPairs}), avec la
   * progression de chacune.</p>
   *
   * <p>Les options du sélecteur sont celles des événements, `exif: false`
   * compris — il manquait, et l'EXIF d'une photo porte la position GPS.</p>
   */
  const add = async (source: 'library' | 'camera') => {
    if (remaining <= 0 || disabled || isUploading) return;
    setIsUploading(true);
    setProgress({});
    try {
      // Les memes options que le parcours evenement (`media-photos.ts:219-223`).
      const options = {
        mediaTypes: ['images'] as ['images'],
        allowsEditing: false,
        quality: 1,
        exif: false,
      };
      const picked = source === 'library'
        ? await pickFromLibrary({ ...options, allowsMultipleSelection: true, selectionLimit: remaining })
        : await captureFromCamera('photo', options);
      if (picked.cancelled) return;

      const uris = picked.assets.slice(0, remaining).map((asset) => asset.uri);
      setProgress(Object.fromEntries(uris.map((uri) => [uri, 0])));
      const results = await uploadPhotosInPairs(uris, (uri, ratio) => {
        setProgress((current) => ({ ...current, [uri]: ratio }));
      });

      const uploaded = results.filter((result) => result.mediaId).map((result) => String(result.mediaId));
      if (uploaded.length > 0) onChange([...mediaIds, ...uploaded]);
      // Un echec sur cinq ne doit pas faire perdre les quatre autres.
      const failed = results.length - uploaded.length;
      if (failed > 0) {
        Alert.alert(
          failed === results.length ? t('places.photoNotAdded') : t('places.somePhotosNotAdded'),
          failed === results.length
            ? t('places.photoUploadFailed')
            : t('places.photosPartlyFailed', { count: failed, total: results.length }),
        );
      }
    } catch (error) {
      Alert.alert(
        t('places.photoNotAdded'),
        error instanceof YeyamoMediaPickerError
          ? error.message
          : t('places.photoUploadFailed'),
      );
    } finally {
      setIsUploading(false);
      setProgress({});
    }
  };

  const move = (from: number, to: number) => {
    if (disabled || to < 0 || to >= mediaIds.length) return;
    const next = [...mediaIds];
    const [moved] = next.splice(from, 1);
    next.splice(to, 0, moved);
    onChange(next);
  };

  const remove = (index: number) => {
    if (disabled) return;
    onChange(mediaIds.filter((_, position) => position !== index));
  };

  return (
    <View>
      <Text className="text-sm" style={{ color: colors.textSecondary }}>
        {t('places.firstPhotoIsCover')}
        {` ${t('places.upToPhotos', { max: MAX_PLACE_PHOTOS })}`}
      </Text>

      <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ paddingVertical: 16 }}>
        {mediaIds.map((mediaId, index) => (
          <View
            key={mediaId}
            className="mr-3 w-40 overflow-hidden border"
            style={{ borderRadius: 12, borderColor: colors.border, backgroundColor: colors.card }}
          >
            <Image source={{ uri: mediaThumbnailUrl(mediaId) }} style={{ width: '100%', height: 112 }} contentFit="cover" />
            {index === 0 ? (
              <View className="absolute left-2 top-2 px-2 py-1" style={{ borderRadius: 12, backgroundColor: colors.primary }}>
                <Text className="text-[10px] font-extrabold" style={{ color: '#FFFFFF' }}>{t('places.cover')}</Text>
              </View>
            ) : null}
            <View className="flex-row items-center justify-between px-2 py-2">
              <TouchableOpacity
                onPress={() => move(index, index - 1)}
                disabled={disabled || index === 0}
                className="h-9 w-9 items-center justify-center"
                style={{ borderRadius: 12, backgroundColor: colors.elevated, opacity: index === 0 ? 0.4 : 1 }}
                accessibilityRole="button"
                accessibilityLabel={t('places.movePhotoBack', { number: index + 1 })}
              >
                <Icon library="ionicons" name="chevron-back" size={18} color={colors.text} />
              </TouchableOpacity>
              {index > 0 ? (
                <TouchableOpacity
                  onPress={() => move(index, 0)}
                  disabled={disabled}
                  className="h-9 flex-1 items-center justify-center px-2"
                  style={{ borderRadius: 12, backgroundColor: colors.elevated }}
                  accessibilityRole="button"
                  accessibilityLabel={t('places.setPhotoAsCover', { number: index + 1 })}
                >
                  <Text className="text-[11px] font-bold" style={{ color: colors.primary }}>{t('places.cover')}</Text>
                </TouchableOpacity>
              ) : (
                <View className="flex-1" />
              )}
              <TouchableOpacity
                onPress={() => move(index, index + 1)}
                disabled={disabled || index === mediaIds.length - 1}
                className="h-9 w-9 items-center justify-center"
                style={{
                  borderRadius: 12,
                  backgroundColor: colors.elevated,
                  opacity: index === mediaIds.length - 1 ? 0.4 : 1,
                }}
                accessibilityRole="button"
                accessibilityLabel={t('places.movePhotoForward', { number: index + 1 })}
              >
                <Icon library="ionicons" name="chevron-forward" size={18} color={colors.text} />
              </TouchableOpacity>
            </View>
            <TouchableOpacity
              onPress={() => remove(index)}
              disabled={disabled}
              className="items-center py-2"
              style={{ borderTopWidth: 1, borderTopColor: colors.border }}
              accessibilityRole="button"
              accessibilityLabel={t('places.removePhoto', { number: index + 1 })}
            >
              <Text className="text-xs font-bold" style={{ color: colors.primary }}>{t('places.remove')}</Text>
            </TouchableOpacity>
          </View>
        ))}

        {remaining > 0 ? (
          <View className="mr-3 w-40">
            <TouchableOpacity
              onPress={() => void add('library')}
              disabled={disabled || isUploading}
              className="items-center justify-center border"
              style={{ height: 112, borderRadius: 12, borderColor: colors.border, backgroundColor: colors.elevated }}
              accessibilityRole="button"
              accessibilityLabel={t('places.pickFromGallery')}
            >
              {isUploading
                ? (
                  /*
                   * G2.1. La progression, et pas seulement un rond qui tourne.
                   * Le compte des photos terminees d'abord -- c'est ce qu'on
                   * regarde -- puis le pourcentage de celles en vol.
                   */
                  <View className="items-center">
                    <ActivityIndicator color={colors.primary} />
                    {pending.total > 0 ? (
                      <Text className="mt-1 text-[11px] font-bold" style={{ color: colors.primary }}>
                        {`${pending.done}/${pending.total}`}
                      </Text>
                    ) : null}
                  </View>
                )
                : <Icon library="ionicons" name="images-outline" size={26} color={colors.textSecondary} />}
              <Text className="mt-2 text-xs font-bold" style={{ color: colors.textSecondary }}>
                {mediaIds.length === 0 ? t('places.addCover') : t('places.addPhoto')}
              </Text>
            </TouchableOpacity>
            <TouchableOpacity
              onPress={() => void add('camera')}
              disabled={disabled || isUploading}
              className="mt-2 items-center justify-center py-2"
              style={{ borderRadius: 12, backgroundColor: colors.elevated }}
              accessibilityRole="button"
              accessibilityLabel={t('places.takePhoto')}
            >
              <Text className="text-xs font-bold" style={{ color: colors.primary }}>{t('places.takePhoto')}</Text>
            </TouchableOpacity>
          </View>
        ) : null}
      </ScrollView>

      {mediaIds.length === 0 ? (
        <View className="flex-row items-center border px-4 py-3" style={{ borderRadius: 12, borderColor: colors.border, backgroundColor: colors.card }}>
          <Icon library="ionicons" name="information-circle-outline" size={18} color={colors.primary} />
          <Text className="ml-3 flex-1 text-xs" style={{ color: colors.textSecondary }}>{t(PLACE_COVER_REQUIRED_KEY)}</Text>
        </View>
      ) : null}
    </View>
  );
}
