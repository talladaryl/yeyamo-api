import { useTypedT } from '@/features/language/useT';
import { useRef, useState } from 'react';
import { Alert, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { Image } from 'expo-image';
import { useVideoPlayer, VideoView } from 'expo-video';
import { usePausableMediaPlayback } from '@/features/media/usePlaybackGate';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { useYeyamoMediaPicker } from '@/components/media/useYeyamoMediaPicker';
import { YeyamoImageFilterEditor } from '@/components/media/YeyamoImageFilterEditor';
import { isVideoAsset, resolveMediaMimeType, type PickedMediaAsset } from '@/features/media/media.utils';
import { traceMediaRuntime } from '@/features/media/media.runtime-trace';
import { MAX_VIDEO_SECONDS, rejectUnusableVideo } from '@/features/media/video-limits';
import { videoDurationSeconds } from '@/features/media/video-compression';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { Input } from '@/components/ui/Input';
import { useCreateStore } from '@/features/create/create.store';
import { useThemeStore } from '@/features/theme/theme.store';

export default function CreateEventScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const initial = useRef(useCreateStore.getState().eventForm).current;
  const setEventForm = useCreateStore((state) => state.setEventForm);
  const resetEventForm = useCreateStore((state) => state.resetEventForm);
  const { pickFromLibrary, takePhoto } = useYeyamoMediaPicker();
  const [coverImage, setCoverImage] = useState<string | null>(initial.cover_image_url ?? null);
  const [editingCover, setEditingCover] = useState<PickedMediaAsset | null>(null);
  const [coverMimeType, setCoverMimeType] = useState<string | null>(initial.cover_image_mime_type ?? null);
  const [coverIsVideo, setCoverIsVideo] = useState(
    (initial.cover_image_mime_type ?? '').startsWith('video/'),
  );
  const [title, setTitle] = useState(initial.title ?? '');
  const [description, setDescription] = useState(initial.description ?? '');

  /**
   * La couverture : une image ou une VIDÉO (T2-D 4.1).
   *
   * <p>Elle n'acceptait que `['images']` -- avec un recadrage 16:9 imposé -- et
   * le serveur refusait de toute façon tout média qui n'était pas une image
   * (`MediaOwnershipClient:55`). Les deux refus sont levés.</p>
   *
   * <p>`allowsEditing` reste pour une image seule : le recadrage 16:9 cadre la
   * couverture. Une vidéo, elle, ne passe PAS par l'éditeur de filtres -- il ne
   * sait traiter que des pixels fixes -- et garde son ratio réel, que la page de
   * l'événement respecte.</p>
   */
  const pickCoverImage = async () => {
    try {
      const result = await pickFromLibrary({
        mediaTypes: ['images', 'videos'],
        allowsEditing: true,
        aspect: [16, 9],
        quality: 1,
        // Honoré par la galerie sur Android ; sur iOS la durée est vérifiée
        // après coup par `rejectUnusableVideo`, comme pour une publication.
        videoMaxDuration: MAX_VIDEO_SECONDS,
      });
      if (result.cancelled) return;
      const asset = result.assets[0];
      if (!asset) return;
      const refusal = rejectUnusableVideo([asset]);
      if (refusal) {
        /*
         * G1 R31. Le refus est TRACE.
         *
         * <p>C'est l'explication des « trois PICK vidéo d'affilée sans suite »
         * du journal du 30/12 : `PICK` est tracé après une sélection réussie,
         * puis ni le refus ni l'acceptation n'écrivaient quoi que ce soit. Du
         * journal seul, on ne pouvait donc pas savoir si la garde des soixante
         * secondes avait joué ou si la vidéo avait été retenue — et c'est
         * exactement la question que la recette posait.</p>
         *
         * <p>Aucune donnée personnelle : le type du média et la durée mesurée,
         * jamais le nom du fichier ni son chemin.</p>
         */
        traceMediaRuntime('EVENT_COVER_VIDEO_REJECTED', {
          flow: 'outing-cover',
          seconds: videoDurationSeconds(asset) === null ? null : Math.round(videoDurationSeconds(asset) as number),
          limit: MAX_VIDEO_SECONDS,
        });
        Alert.alert(translate('create.videoTooLongOrTooLarge'), refusal);
        return;
      }
      if (isVideoAsset(asset)) {
        traceMediaRuntime('EVENT_COVER_VIDEO_ACCEPTED', {
          flow: 'outing-cover',
          seconds: videoDurationSeconds(asset) === null ? null : Math.round(videoDurationSeconds(asset) as number),
        });
        acceptVideoCover(asset);
        return;
      }
      setEditingCover(asset);
    } catch (error) {
      Alert.alert(translate('media.mediaUnavailable'), error instanceof Error ? error.message : translate('create.tryAgainShortly'));
    }
  };

  /**
   * Retient une vidéo comme couverture.
   *
   * <p>La compression -- 720p, métadonnées retirées, position GPS comprise -- se
   * fait à l'envoi, comme pour une publication : la refaire ici la ferait deux
   * fois si l'organisateur change d'avis à l'étape suivante.</p>
   */
  const acceptVideoCover = (asset: PickedMediaAsset) => {
    setCoverImage(asset.uri);
    setCoverMimeType(resolveMediaMimeType(asset));
    setCoverIsVideo(true);
    setEventForm({ cover_media_id: null, cover_media_uri: null });
  };

  const captureCoverImage = async () => {
    try {
      const result = await takePhoto({ allowsEditing: true, aspect: [16, 9], quality: 0.9 });
      if (result.cancelled || !result.assets[0]) return;
      const asset = result.assets[0];
      setCoverIsVideo(false);
      setEditingCover(asset);
    } catch (error) {
      Alert.alert(translate('create.cameraUnavailable'), error instanceof Error ? error.message : translate('create.tryAgainShortly'));
    }
  };

  const continueToLocation = () => {
    if (!title.trim()) {
      Alert.alert(translate('create.titleRequired'), translate('create.giveYourOutingATitleToContinue'));
      return;
    }
    setEventForm({ title: title.trim(), description: description.trim(), cover_image_url: coverImage, cover_image_mime_type: coverMimeType });
    router.push('/(create)/event-location');
  };

  const exit = () => {
    if (!title && !description && !coverImage) {
      router.back();
      return;
    }
    Alert.alert(translate('create.leaveWithoutFinishing'), translate('create.yourOutingDetailsWillBeLost'), [
      { text: translate('common.continue'), style: 'cancel' },
      { text: translate('create.leave'), style: 'destructive', onPress: () => { resetEventForm(); router.back(); } },
    ]);
  };

  return <YeyamoFormScreen footer={<YeyamoFormFooter onContinue={continueToLocation} continueLabel={translate('common.continue')} />}>
    <YeyamoFormProgress currentStep={1} totalSteps={5} label={translate('create.createAnOuting')} />
    <YeyamoFormStep title={translate('create.whatOutingAreYouPlanning')} description={translate('create.introduceTheActivityToPeopleWhoMight')}>
      <View className="gap-5">
        <View className="overflow-hidden rounded-2xl border" style={{ borderColor: colors.border, backgroundColor: colors.surface }}>
          {coverImage
            ? coverIsVideo
              /* T2-D 4.1. Une vidéo de couverture se LIT : l'organisateur doit
                 pouvoir la vérifier avant de continuer. Elle passe par le
                 contrôleur unique de CP 1, comme l'aperçu d'une publication. */
              ? <CoverVideoPreview uri={coverImage} />
              : <Image source={{ uri: coverImage }} style={{ width: '100%', height: 190 }} contentFit="cover" accessibilityLabel={translate('create.coverImagePreview')} /> : <View className="h-44 items-center justify-center px-6"><Icon name="image-outline" size={42} color={colors.textMuted} /><Text className="mt-3 text-center text-sm" style={{ color: colors.textSecondary }}>{translate('create.addAnImageToMakeYourOuting')}</Text></View>}
          <View className="flex-row gap-3 p-3">
            <View className="flex-1"><Button label={coverImage ? translate('chat.replace') : translate('create.imageOrVideo')} variant="secondary" size="sm" onPress={() => void pickCoverImage()} /></View>
            <Button label={translate('create.camera')} variant="secondary" size="sm" fullWidth={false} onPress={() => void captureCoverImage()} />
            {coverImage ? <Button label={translate('places.remove')} variant="ghost" size="sm" fullWidth={false} onPress={() => { setCoverImage(null); setCoverMimeType(null); setCoverIsVideo(false); setEventForm({ cover_media_id: null, cover_media_uri: null }); }} /> : null}
          </View>
        </View>
        <Input label={translate('create.outingTitle')} value={title} onChangeText={setTitle} placeholder={translate('create.eGHikingMountCameroon')} maxLength={100} autoCapitalize="sentences" returnKeyType="next" />
        <Input label={translate('events.description')} value={description} onChangeText={setDescription} placeholder={translate('create.describeTheActivityTheAtmosphereAndWhat')} multiline maxLength={500} returnKeyType="default" blurOnSubmit={false} />
        <View className="rounded-xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.accentSoft }}>
          <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('create.youllChooseTheLocationScheduleAndCapacity')}</Text>
        </View>
        <Button label={translate('create.cancelCreation')} variant="ghost" onPress={exit} />
      </View>
    </YeyamoFormStep>
    {editingCover ? <YeyamoImageFilterEditor asset={editingCover} onCancel={() => setEditingCover(null)} onConfirm={(filtered) => { setCoverImage(filtered.uri); setCoverMimeType(filtered.mimeType ?? 'image/jpeg'); setCoverIsVideo(false); setEventForm({ cover_media_id: null, cover_media_uri: null }); setEditingCover(null); }} /> : null}
  </YeyamoFormScreen>;
}

/**
 * L'aperçu d'une vidéo de couverture (T2-D 4.1).
 *
 * <p>Un composant à part, et non un lecteur dans l'écran : un crochet ne peut
 * pas être conditionnel, et la couverture n'est pas toujours une vidéo.</p>
 *
 * <p>CP 1.2. Les commandes natives lancent la lecture ; le contrôleur l'arrête
 * quand on quitte l'écran de création, quand l'application passe en arrière-plan,
 * et dès qu'un autre lecteur réclame la lecture.</p>
 */
function CoverVideoPreview({ uri }: { uri: string }) {
  const translate = useTypedT();
  const player = useVideoPlayer(uri, (current) => { current.pause(); });
  usePausableMediaPlayback(`create-event-cover:${uri}`, player);
  return <VideoView player={player} style={{ width: '100%', height: 190 }} contentFit="cover" nativeControls accessibilityLabel={translate('create.coverVideoPreview')} />;
}
