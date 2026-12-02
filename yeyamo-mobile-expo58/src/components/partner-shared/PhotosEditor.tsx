import { ActivityIndicator, Text, TouchableOpacity, View } from 'react-native';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { movePhoto, type EventPhoto, type PhotoSource } from '@/features/partner-shared/media-photos';
import { MEDIA_MAXIMUM } from '@/features/partner-shared/media-photos';

/**
 * La galerie d'un événement : de 1 à 5 photos, la première servant de couverture.
 *
 * <p>L'ordre compte : il devient `mediaIds` et la position 0 devient `coverMediaId`
 * côté serveur. Les flèches déplacent une photo d'un cran — c'est ainsi que le
 * partenaire choisit sa couverture.</p>
 */
export function PhotosEditor({
  photos,
  invalidMediaIds,
  onChange,
  onPick,
  onRetry,
  /** « Photos de l'événement » par défaut ; « Photos de l'offre » pour une offre. */
  label = 'Photos de l’événement',
}: {
  photos: EventPhoto[];
  invalidMediaIds?: string[];
  onChange: (photos: EventPhoto[]) => void;
  onPick: (source: PhotoSource) => void;
  onRetry: (index: number) => void;
  label?: string;
}) {
  const colors = useThemeStore((state) => state.colors);
  const remaining = MEDIA_MAXIMUM - photos.length;

  return (
    <View>
      <Text className="text-sm font-semibold" style={{ color: colors.text }}>
        {label} ({photos.length} / {MEDIA_MAXIMUM})
      </Text>
      <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
        La première photo sert de couverture. Au moins une photo est nécessaire pour publier.
      </Text>

      <View className="mt-3 flex-row gap-3">
        <TouchableOpacity
          onPress={() => onPick('library')}
          disabled={remaining <= 0}
          accessibilityRole="button"
          className="flex-1 flex-row items-center justify-center gap-2 px-3"
          style={{
            minHeight: 48,
            borderRadius: 12,
            borderWidth: 1,
            borderColor: colors.border,
            opacity: remaining <= 0 ? 0.5 : 1,
          }}
        >
          <Icon library="feather" name="image" size={17} color={colors.primary} />
          <Text className="text-xs font-bold" style={{ color: colors.primary }}>Galerie</Text>
        </TouchableOpacity>
        <TouchableOpacity
          onPress={() => onPick('camera')}
          disabled={remaining <= 0}
          accessibilityRole="button"
          className="flex-1 flex-row items-center justify-center gap-2 px-3"
          style={{
            minHeight: 48,
            borderRadius: 12,
            borderWidth: 1,
            borderColor: colors.border,
            opacity: remaining <= 0 ? 0.5 : 1,
          }}
        >
          <Icon library="feather" name="camera" size={17} color={colors.primary} />
          <Text className="text-xs font-bold" style={{ color: colors.primary }}>Appareil photo</Text>
        </TouchableOpacity>
      </View>

      {photos.map((photo, index) => {
        const invalid = Boolean(photo.mediaId && invalidMediaIds?.includes(photo.mediaId));
        return (
          <View
            key={`${photo.uri}-${index}`}
            className="mt-3 flex-row items-center p-2.5"
            style={{
              borderRadius: 12,
              borderWidth: 1,
              borderColor: invalid || photo.state === 'failed' ? colors.danger : colors.border,
              backgroundColor: colors.card,
            }}
          >
            <View className="overflow-hidden" style={{ width: 72, height: 54, borderRadius: 12, backgroundColor: colors.elevated }}>
              <Image source={{ uri: photo.uri }} style={{ width: '100%', height: '100%' }} contentFit="cover" />
              {photo.state === 'uploading' ? (
                <View className="absolute inset-0 items-center justify-center" style={{ backgroundColor: colors.overlay }}>
                  <ActivityIndicator color="#FFFFFF" size="small" />
                </View>
              ) : null}
            </View>
            <View className="ml-3 flex-1">
              {index === 0 ? (
                <Text className="text-[11px] font-bold" style={{ color: colors.primary }}>Couverture</Text>
              ) : null}
              <Text className="text-xs" style={{ color: colors.textSecondary }}>
                {photo.state === 'uploading' ? 'Envoi en cours…'
                  : photo.state === 'failed' ? 'Envoi échoué'
                    : invalid ? 'Cette image a été refusée' : 'Prête'}
              </Text>
              {photo.state === 'failed' || invalid ? (
                <TouchableOpacity onPress={() => onRetry(index)} accessibilityRole="button" style={{ minHeight: 32, justifyContent: 'center' }}>
                  <Text className="text-xs font-bold" style={{ color: colors.primary }}>Réessayer</Text>
                </TouchableOpacity>
              ) : null}
            </View>
            <Arrow icon="arrow-left" disabled={index === 0} onPress={() => onChange(movePhoto(photos, index, -1))} label="Déplacer vers la gauche" />
            <Arrow icon="arrow-right" disabled={index === photos.length - 1} onPress={() => onChange(movePhoto(photos, index, 1))} label="Déplacer vers la droite" />
            <TouchableOpacity
              onPress={() => onChange(photos.filter((_item, position) => position !== index))}
              accessibilityRole="button"
              accessibilityLabel="Retirer cette photo"
              className="h-11 w-11 items-center justify-center"
            >
              <Icon library="feather" name="trash-2" size={16} color={colors.danger} />
            </TouchableOpacity>
          </View>
        );
      })}
    </View>
  );
}

function Arrow({
  icon,
  disabled,
  onPress,
  label,
}: {
  icon: string;
  disabled: boolean;
  onPress: () => void;
  label: string;
}) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <TouchableOpacity
      onPress={onPress}
      disabled={disabled}
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityState={{ disabled }}
      className="h-11 w-11 items-center justify-center"
      style={{ opacity: disabled ? 0.3 : 1 }}
    >
      <Icon library="feather" name={icon} size={16} color={colors.text} />
    </TouchableOpacity>
  );
}
