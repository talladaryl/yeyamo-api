import { useTypedT } from '@/features/language/useT';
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
  label: labelProp,
  onPickVideo,
  video,
  onRemoveVideo,
}: {
  photos: EventPhoto[];
  invalidMediaIds?: string[];
  onChange: (photos: EventPhoto[]) => void;
  onPick: (source: PhotoSource) => void;
  onRetry: (index: number) => void;
  label?: string;
  /**
   * F2.1. Proposer UNE vidéo à la place des photos.
   *
   * <p>Facultatif : l'éditeur d'une offre ne le passe pas, et son étape reste
   * exactement ce qu'elle était — des photos, et rien d'autre.</p>
   */
  onPickVideo?: (source: PhotoSource) => void;
  /** La vidéo en cours d'envoi ou envoyée, quand il y en a une. */
  video?: { uri: string; mediaId: string | null; progress: number; cancel: () => void } | null;
  /** Retire la vidéo choisie. */
  onRemoveVideo?: () => void;
}) {
  const translate = useTypedT();
  const label = labelProp ?? translate('partner.eventPhotos');
  const colors = useThemeStore((state) => state.colors);
  const remaining = MEDIA_MAXIMUM - photos.length;
  const videoOffered = Boolean(onPickVideo);
  const hasVideo = Boolean(video);

  return (
    <View>
      <Text className="text-sm font-semibold" style={{ color: colors.text }}>
        {videoOffered ? translate('partner.photosOrVideo') : label}
        {hasVideo ? '' : ` (${photos.length} / ${MEDIA_MAXIMUM})`}
      </Text>
      <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
        {videoOffered
          ? (hasVideo
            ? translate('partner.oneVideoUpTo60SecondsAnd')
            : translate('partner.addUpTo5PhotosWithThe'))
          : translate('partner.theFirstPhotoIsTheCoverAdd')}
      </Text>

      {/*
        F2.1. La vidéo choisie : sa progression, et de quoi l'annuler ou la
        retirer. Tant qu'elle est là, les boutons de photos disparaissent — les
        deux ne coexistent pas, et proposer les deux laisserait croire le
        contraire.
      */}
      {video ? (
        <View
          className="mt-3 p-3"
          style={{ borderRadius: 12, borderWidth: 1, borderColor: colors.border, backgroundColor: colors.card }}
        >
          <Text className="text-sm font-semibold" style={{ color: colors.text }}>
            {video.mediaId ? translate('partner.videoReady') : translate('partner.uploadingVideo')}
          </Text>
          {video.mediaId ? null : (
            <View className="mt-2 h-2 overflow-hidden" style={{ borderRadius: 999, backgroundColor: colors.elevated }}>
              <View
                className="h-full"
                style={{
                  width: `${Math.round(Math.min(1, Math.max(0, video.progress)) * 100)}%`,
                  backgroundColor: colors.primary,
                  borderRadius: 999,
                }}
              />
            </View>
          )}
          <TouchableOpacity
            onPress={() => (video.mediaId ? onRemoveVideo?.() : video.cancel())}
            accessibilityRole="button"
            accessibilityLabel={video.mediaId ? translate('partner.removeVideo') : translate('partner.cancelVideoUpload')}
            className="mt-3 items-center justify-center px-4"
            style={{ minHeight: 44, borderRadius: 12, borderWidth: 1, borderColor: colors.border }}
          >
            <Text className="text-sm font-bold" style={{ color: colors.text }}>
              {video.mediaId ? translate('partner.removeVideo') : translate('common.cancel')}
            </Text>
          </TouchableOpacity>
        </View>
      ) : null}

      {hasVideo ? null : (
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
          <Text className="text-xs font-bold" style={{ color: colors.primary }}>{translate('create.gallery')}</Text>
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
          <Text className="text-xs font-bold" style={{ color: colors.primary }}>{translate('partner.camera')}</Text>
        </TouchableOpacity>
      </View>
      )}

      {/*
        F2.1. Le bouton de la vidéo, sur sa propre ligne : il REMPLACE les photos
        au lieu de s'y ajouter, et le mettre à côté d'elles laisserait croire
        qu'on peut avoir les deux.
      */}
      {videoOffered && !hasVideo ? (
        <TouchableOpacity
          onPress={() => onPickVideo?.('library')}
          accessibilityRole="button"
          accessibilityLabel={translate('partner.chooseAVideoInsteadOfPhotos')}
          className="mt-3 flex-row items-center justify-center gap-2 px-3"
          style={{ minHeight: 48, borderRadius: 12, borderWidth: 1, borderColor: colors.border }}
        >
          <Icon library="feather" name="video" size={17} color={colors.primary} />
          <Text className="text-xs font-bold" style={{ color: colors.primary }}>
            {photos.length ? translate('partner.replaceWithAVideo') : translate('partner.chooseAVideo')}
          </Text>
        </TouchableOpacity>
      ) : null}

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
                <Text className="text-[11px] font-bold" style={{ color: colors.primary }}>{translate('places.cover')}</Text>
              ) : null}
              <Text className="text-xs" style={{ color: colors.textSecondary }}>
                {photo.state === 'uploading' ? translate('partner.uploading')
                  : photo.state === 'failed' ? translate('partner.uploadFailed')
                    : invalid ? translate('partner.thisImageWasRejected') : translate('partner.ready')}
              </Text>
              {photo.state === 'failed' || invalid ? (
                <TouchableOpacity onPress={() => onRetry(index)} accessibilityRole="button" style={{ minHeight: 32, justifyContent: 'center' }}>
                  <Text className="text-xs font-bold" style={{ color: colors.primary }}>{translate('common.retry')}</Text>
                </TouchableOpacity>
              ) : null}
            </View>
            <Arrow icon="arrow-left" disabled={index === 0} onPress={() => onChange(movePhoto(photos, index, -1))} label={translate('partner.moveLeft')} />
            <Arrow icon="arrow-right" disabled={index === photos.length - 1} onPress={() => onChange(movePhoto(photos, index, 1))} label={translate('partner.moveRight')} />
            <TouchableOpacity
              onPress={() => onChange(photos.filter((_item, position) => position !== index))}
              accessibilityRole="button"
              accessibilityLabel={translate('partner.removeThisPhoto')}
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
