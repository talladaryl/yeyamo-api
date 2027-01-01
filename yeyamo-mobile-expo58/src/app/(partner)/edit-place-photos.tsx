import { useEffect, useState } from 'react';
import { ActivityIndicator, Alert, Text, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useQueryClient } from '@tanstack/react-query';
import { CTAButton } from '@/components/ui/CTAButton';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { PlacePhotosEditor, PLACE_COVER_REQUIRED_KEY } from '@/components/places/PlacePhotosEditor';
import { usePlaceDetail } from '@/features/places/usePlaces';
import { placesApi } from '@/features/places/places.api';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';

function messageFor(error: unknown) {
  return typeof error === 'object' && error !== null && 'message' in error && typeof error.message === 'string'
    ? error.message
    : 'Les photos n’ont pas pu être enregistrées. Réessayez plus tard.';
}

/**
 * Modifier les photos d'un lieu déjà publié (P2 e).
 *
 * <p><strong>Pourquoi cet écran existe.</strong> Les six lieux publiés en
 * production n'ont aucune photo, et le parcours de création n'en demandait pas.
 * Sans cet écran, leur seule issue serait le repli par catégorie, pour toujours :
 * aucun chemin de l'application ne permettait d'ajouter une image à un lieu
 * existant.</p>
 *
 * <p>Il passe par `PATCH /places/{id}/media`, qui ne touche QUE la galerie.
 * `PUT /places/{id}` aurait exigé de relire puis de renvoyer toute la fiche, et le
 * moindre champ oublié l'aurait effacée.</p>
 */
export default function EditPlacePhotosScreen() {
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const t = useT();
  const queryClient = useQueryClient();
  const params = useLocalSearchParams<{ placeId?: string }>();
  const placeId = typeof params.placeId === 'string' ? params.placeId : '';
  const place = usePlaceDetail(placeId);
  const [mediaIds, setMediaIds] = useState<string[] | null>(null);
  const [isSaving, setIsSaving] = useState(false);

  /*
   * La galerie actuelle, une seule fois.
   *
   * <p>`photos` du détail d'un lieu porte des URL ; ce qu'il faut ici, ce sont les
   * identifiants. `media_ids` les expose depuis P2 e — sans eux, réordonner
   * reviendrait à tout re-téléverser.</p>
   */
  useEffect(() => {
    if (mediaIds == null && place.data) setMediaIds(place.data.media_ids ?? []);
  }, [mediaIds, place.data]);

  const save = async () => {
    if (!placeId || mediaIds == null || mediaIds.length === 0) return;
    setIsSaving(true);
    try {
      await placesApi.updatePlaceMedia(placeId, mediaIds.map((mediaId, index) => ({
        mediaId,
        type: 'IMAGE' as const,
        displayOrder: index,
      })));
      await queryClient.invalidateQueries({ queryKey: ['place'] });
      await queryClient.invalidateQueries({ queryKey: ['explore'] });
      Alert.alert('Photos enregistrées', 'La couverture apparaîtra dans Explorer dès la prochaine synchronisation.', [
        { text: 'Continuer', onPress: () => router.back() },
      ]);
    } catch (error) {
      Alert.alert('Enregistrement impossible', messageFor(error));
    } finally {
      setIsSaving(false);
    }
  };

  const hasCover = (mediaIds ?? []).length > 0;

  return (
    <YeyamoFormScreen
      footer={(
        <View className="px-4 py-3">
          {!hasCover ? (
            <Text className="mb-2 text-center text-xs" style={{ color: colors.textSecondary }}>
              {t(PLACE_COVER_REQUIRED_KEY)}
            </Text>
          ) : null}
          <View className="flex-row gap-3">
            <View className="flex-1">
              <CTAButton title="Retour" variant="secondary" onPress={() => router.back()} disabled={isSaving} />
            </View>
            <View className="flex-1">
              <CTAButton title="Enregistrer" onPress={() => void save()} loading={isSaving} disabled={!hasCover} />
            </View>
          </View>
        </View>
      )}
    >
      <View className="px-4 py-6">
        <Text className="mb-2 text-xl font-extrabold" style={{ color: colors.text }}>
          {place.data?.name ?? 'Photos du lieu'}
        </Text>
        {place.isLoading && mediaIds == null ? (
          <ActivityIndicator color={colors.primary} />
        ) : place.isError ? (
          <Text className="text-sm" style={{ color: colors.textSecondary }}>
            Ce lieu n’a pas pu être chargé. Revenez en arrière et réessayez.
          </Text>
        ) : (
          <PlacePhotosEditor
            mediaIds={mediaIds ?? []}
            onChange={setMediaIds}
            disabled={isSaving}
          />
        )}
      </View>
    </YeyamoFormScreen>
  );
}
