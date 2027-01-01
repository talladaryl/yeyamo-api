import { useTypedT } from '@/features/language/useT';
import { useEffect, useMemo, useRef, useState } from 'react';
import { ActivityIndicator, Alert, Dimensions, Keyboard, KeyboardAvoidingView, Platform, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { Image } from 'expo-image';
import { useVideoPlayer, VideoView } from 'expo-video';
import { usePausableMediaPlayback } from '@/features/media/usePlaybackGate';
import { SafeAreaView } from 'react-native-safe-area-context';
import { AndroidLightSystemBars } from '@/components/navigation/AndroidLightSystemBars';
import { Icon } from '@/components/ui/Icon';
import { Input } from '@/components/ui/Input';
import { useYeyamoMediaPicker, YeyamoMediaPickerError } from '@/components/media/useYeyamoMediaPicker';
import { InlineErrorBanner } from '@/components/feedback/InlineErrorBanner';
import { YeyamoImageFilterEditor } from '@/components/media/YeyamoImageFilterEditor';
import { isVideoAsset, normalizeImageForUpload, toMediaFormData, type PickedMediaAsset } from '@/features/media/media.utils';
import { VideoLimitError, compressVideoForUpload } from '@/features/media/video-compression';
import { mediaUploadTimeoutMs } from '@/features/media/media.api';
import { useUploadMedia } from '@/features/post/usePost';
import { useCreateStory } from '@/features/story/useStory';
import type { StoryCaptionFont, StoryCaptionStyle } from '@/features/story/types';
import { getUserMessage } from '@/services/api/errors';
import { createIdempotencyKey } from '@/services/api/contracts';
import { traceStoryRuntime } from '@/features/social/social.runtime-trace';

const { width, height } = Dimensions.get('window');
const imageDurations = [5, 10, 15] as const;

function fontOptions(translate: ReturnType<typeof useTypedT>): { id: StoryCaptionFont; label: string }[] {
  return [
  { id: 'SYSTEM', label: translate('stories.systemFont') },
  { id: 'SERIF', label: 'Serif' },
  { id: 'MONOSPACE', label: 'Mono' },
  { id: 'SANS_SERIF', label: 'Sans' },
  { id: 'CONDENSED', label: translate('stories.condensedFont') },
];
}
const defaultCaptionStyle: StoryCaptionStyle = { font_family: 'SYSTEM', bold: false, italic: false, underline: false, strikethrough: false };

function StoryPreviewVideo({ uri }: { uri: string }) {
  const player = useVideoPlayer(uri, (instance) => { instance.pause(); instance.loop = true; });
  // CP 1.2. L'apercu boucle : sans cette inscription, une lecture lancee a la
  // main continuait indefiniment apres qu'on avait quitte l'ecran.
  usePausableMediaPlayback(`create-story:${uri}`, player);
  return <VideoView player={player} style={{ width, height }} contentFit="cover" nativeControls />;
}

function videoDurationSeconds(asset: PickedMediaAsset | null) {
  if (!asset || !isVideoAsset(asset) || !asset.duration) return null;
  return Math.min(60, Math.max(5, Math.ceil(asset.duration / 1000)));
}

export default function CreateStoryScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const { pickFromLibrary, captureFromCamera } = useYeyamoMediaPicker();
  const [asset, setAsset] = useState<PickedMediaAsset | null>(null);
  const [editingAsset, setEditingAsset] = useState<PickedMediaAsset | null>(null);
  const [caption, setCaption] = useState('');
  const [duration, setDuration] = useState<number>(15);
  const [captionStyle, setCaptionStyle] = useState<StoryCaptionStyle>(defaultCaptionStyle);
  const [error, setError] = useState<string | null>(null);
  const [keyboardVisible, setKeyboardVisible] = useState(false);
  const [uploadedMediaId, setUploadedMediaId] = useState<string | null>(null);
  const [submissionKey, setSubmissionKey] = useState<string | null>(null);
  /** C3 M2.1. `true` pendant la compression locale, avant tout transfert. */
  const [preparing, setPreparing] = useState(false);
  /** C5 K6. `true` pendant la conversion d'une photo HEIC, avant les filtres. */
  const [converting, setConverting] = useState(false);
  /** La progression, de 0 a 1 : compression puis envoi. */
  const [progress, setProgress] = useState(0);
  /**
   * La video deja compressee (C3 M2.3).
   *
   * <p>Une reference : un nouvel essai doit reprendre le MEME fichier
   * immediatement, sans attendre un rendu et sans refaire la compression.</p>
   */
  const compressed = useRef<PickedMediaAsset | null>(null);
  const uploadMedia = useUploadMedia();
  const createStory = useCreateStory();
  // C3 M2.3. `preparing` compte : pendant la compression, ni l'envoi ni la
  // creation ne sont « pending », et le bouton restait donc actionnable -- deux
  // appuis auraient lance deux compressions de la meme video.
  const pending = converting || preparing || uploadMedia.isPending || createStory.isPending;
  /** Le libelle du bouton : la phase, puis son avancement. */
  const pendingLabel = converting
    ? translate('create.preparingPhoto')
    : preparing
    ? translate('create.preparingVideoV0', { v0: String(Math.round(progress * 100)) })
    : uploadMedia.isPending
      ? translate('create.uploadingV0', { v0: String(Math.round(progress * 100)) })
      : 'Publication...';
  const videoDuration = useMemo(() => videoDurationSeconds(asset), [asset]);
  const effectiveDuration = videoDuration ?? duration;

  useEffect(() => {
    traceStoryRuntime('STORY_EDITOR_OPEN', { flow: 'story' });
    const showEvent = Platform.OS === 'ios' ? 'keyboardWillShow' : 'keyboardDidShow';
    const hideEvent = Platform.OS === 'ios' ? 'keyboardWillHide' : 'keyboardDidHide';
    const show = Keyboard.addListener(showEvent, () => setKeyboardVisible(true));
    const hide = Keyboard.addListener(hideEvent, () => setKeyboardVisible(false));
    return () => { show.remove(); hide.remove(); };
  }, []);

  /**
   * Ouvre l'etape des filtres sur une photo que la carte graphique sait lire.
   *
   * <p>C5 K6. L'apercu filtre passe par une texture OpenGL
   * (`YeyamoImageFilterEditor`, expo-gl), qui recoit le fichier choisi tel
   * quel. Une photo d'iPhone au format HEIC y donnait un apercu noir, alors
   * que l'etape suivante -- rendue par `expo-image`, donc par le decodeur du
   * systeme -- l'affichait normalement. La conversion existait deja, mais
   * seulement a l'envoi, dans `toMediaFormData` : trop tard pour l'apercu.</p>
   *
   * <p>C'est la fonction de la publication qui est reutilisee, pas une copie :
   * elle ne touche ni un JPEG ni un PNG, qui continuent donc exactement comme
   * avant. Le fichier converti sert ensuite a l'apercu, au filtre et a
   * l'envoi.</p>
   */
  const openPhotoEditor = async (picked: PickedMediaAsset) => {
    setConverting(true);
    try {
      setEditingAsset(await normalizeImageForUpload(picked, 'story', 0));
    } catch (caught) {
      // Une conversion impossible est une vraie erreur : la dire, et ne pas
      // ouvrir les filtres sur un fichier que l'apercu ne saura pas rendre.
      setError(caught instanceof Error
        ? caught.message
        : translate('create.weCouldntPrepareThisPhotoChooseAnother'));
    } finally {
      setConverting(false);
    }
  };

  const chooseMedia = async () => {
    if (pending) return;
    setError(null);
    try {
      const result = await pickFromLibrary({ mediaTypes: ['images', 'videos'], allowsEditing: false, quality: 0.9 });
      if (!result.cancelled && result.assets[0]) {
        setUploadedMediaId(null); setSubmissionKey(null);
        if (isVideoAsset(result.assets[0])) setAsset(result.assets[0]);
        else await openPhotoEditor(result.assets[0]);
      }
    } catch (caught) {
      setError(caught instanceof YeyamoMediaPickerError ? caught.message : translate('create.youCantSelectMediaRightNow'));
    }
  };

  const captureMedia = async (kind: 'photo' | 'video') => {
    if (pending) return;
    setError(null);
    try {
      const result = await captureFromCamera(kind, { allowsEditing: kind === 'photo', quality: 0.9, videoMaxDuration: 60 });
      if (!result.cancelled && result.assets[0]) {
        setUploadedMediaId(null); setSubmissionKey(null);
        if (isVideoAsset(result.assets[0])) setAsset(result.assets[0]);
        else await openPhotoEditor(result.assets[0]);
      }
    } catch (caught) {
      setError(caught instanceof YeyamoMediaPickerError ? caught.message : translate('create.weCantOpenTheCameraRightNow'));
    }
  };

  const publish = async () => {
    if (!asset || pending) return;
    setError(null);
    const idempotencyKey = submissionKey ?? createIdempotencyKey();
    setSubmissionKey(idempotencyKey);
    traceStoryRuntime('STORY_SUBMIT_START', { flow: 'story' });
    let mediaId = uploadedMediaId;
    if (!mediaId) {
      try {
        // C3 M2.1. Une story video passe par la meme compression que la
        // publication : 720p, son conserve, et les memes deux limites.
        // `compressed` garde le fichier produit, pour qu'un nouvel essai
        // n'ait pas a le refaire.
        if (!compressed.current && isVideoAsset(asset)) {
          setPreparing(true);
          try {
            compressed.current = await compressVideoForUpload(asset, {
              flow: 'story',
              onProgress: setProgress,
            });
          } finally {
            setPreparing(false);
          }
        }
        const prepared = compressed.current ?? asset;
        setProgress(0);
        const uploaded = await uploadMedia.mutateAsync({
          formData: await toMediaFormData(prepared, 'story', 0),
          onProgress: setProgress,
          timeoutMs: mediaUploadTimeoutMs(prepared.fileSize ?? asset.fileSize),
        });
        mediaId = String(uploaded.data.id);
        setUploadedMediaId(mediaId);
        traceStoryRuntime('STORY_MEDIA_READY', { flow: 'story', mediaId });
      } catch (caught) {
        // Une limite franchie porte deja son message : la reessayer ne changerait rien.
        setError(caught instanceof VideoLimitError
          ? caught.message
          : translate('create.couldNotUploadTheMediaV0', { v0: String(getUserMessage(caught)) }));
        return;
      }
    }
    try {
      await createStory.mutateAsync({ mediaId, caption: caption.trim() || undefined, captionStyle, durationSeconds: effectiveDuration, idempotencyKey });
      setUploadedMediaId(null);
      setSubmissionKey(null);
      traceStoryRuntime('STORY_UI_SUCCESS', { flow: 'story' });
      Alert.alert(translate('create.storyPublished'), translate('create.yourStoryWillAppearInMessagesFor'), [{ text: translate('create.viewStories'), onPress: () => router.replace('/(tabs)/chats') }]);
    } catch (caught) {
      traceStoryRuntime('STORY_UI_ERROR', { flow: 'story', errorType: caught instanceof Error ? caught.name : 'UnknownError' });
      setError(translate('create.couldNotPublishTheStoryV0', { v0: String(getUserMessage(caught)) }));
    }
  };

  return (
    <KeyboardAvoidingView className="flex-1 bg-black" behavior={Platform.OS === 'ios' ? 'padding' : 'height'}>
      {/* F6.4. La presentation vient du layout, qui declare pour cette route
          exactement les memes valeurs. La redeclarer ici n'ajoutait rien et
          rouvrait la porte a une divergence entre les deux endroits. */}
      <AndroidLightSystemBars />
      {asset ? (
        <View className="absolute inset-0">
          {isVideoAsset(asset) ? <StoryPreviewVideo uri={asset.uri} /> : <Image source={{ uri: asset.uri }} style={{ width, height }} contentFit="cover" />}
        </View>
      ) : (
        <View className="flex-1 items-center justify-center px-10">
          {converting ? (
            <>
              <ActivityIndicator color="#FFFFFF" size="large" />
              <Text className="mt-5 text-center text-base font-semibold text-white">{translate('create.preparingPhoto')}</Text>
              <Text className="mt-2 text-center text-sm text-white/70">{translate('create.preparingThePhotoForPreviewAndFilters')}</Text>
            </>
          ) : (
          <>
          <Icon name="images-outline" size={58} color="#FFFFFF" />
          <Text className="mt-5 text-center text-base font-semibold text-white">{translate('create.createAPhotoOrVideoStory')}</Text>
          <Text className="mt-2 text-center text-sm text-white/70">{translate('create.chooseAMediaFileToUploadBefore')}</Text>
          <TouchableOpacity onPress={() => void chooseMedia()} className="mt-7 rounded-full bg-white px-6 py-3" accessibilityRole="button"><Text className="font-bold text-black">{translate('create.chooseFromGallery')}</Text></TouchableOpacity>
          <View className="mt-3 flex-row gap-3"><TouchableOpacity onPress={() => void captureMedia('photo')} className="rounded-full border border-white/60 px-5 py-3" accessibilityRole="button"><Text className="font-bold text-white">{translate('create.picture')}</Text></TouchableOpacity><TouchableOpacity onPress={() => void captureMedia('video')} className="rounded-full border border-white/60 px-5 py-3" accessibilityRole="button"><Text className="font-bold text-white">{translate('media.video')}</Text></TouchableOpacity></View>
          </>
          )}
        </View>
      )}

      {/* One top column instead of three absolute blocks with magic offsets:
          the error banner has to sit under the controls and above the chips,
          and never at the bottom where the keyboard covers it. */}
      <View className="absolute left-0 right-0 top-0 pt-14">
        <View className="flex-row items-center justify-between px-4">
          <TouchableOpacity onPress={() => router.back()} disabled={pending} className="h-11 w-11 items-center justify-center rounded-full bg-black/50" accessibilityLabel={translate('common.close')}><Icon name="close" size={25} color="#FFFFFF" /></TouchableOpacity>
          {asset ? <TouchableOpacity onPress={() => { setAsset(null); setUploadedMediaId(null); setSubmissionKey(null); }} disabled={pending} className="h-11 w-11 items-center justify-center rounded-full bg-black/50" accessibilityLabel={translate('create.removeMedia')}><Icon name="trash-outline" size={22} color="#FFFFFF" /></TouchableOpacity> : null}
        </View>

        <InlineErrorBanner
          message={error}
          onDismiss={() => setError(null)}
          onRetry={asset ? () => { setError(null); void publish(); } : undefined}
        />

        {asset ? <View className="mt-4 px-4"><ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerClassName="gap-2"><TouchableOpacity onPress={() => void chooseMedia()} disabled={pending} className="rounded-full bg-black/55 px-4 py-2"><Text className="text-xs font-bold text-white">{translate('create.changeMedia')}</Text></TouchableOpacity>{isVideoAsset(asset) ? <View className="rounded-full bg-black/55 px-4 py-2"><Text className="text-xs font-bold text-white">{translate('create.video2')} {effectiveDuration}s</Text></View> : imageDurations.map((value) => <TouchableOpacity key={value} onPress={() => setDuration(value)} disabled={pending} className="rounded-full px-4 py-2" style={{ backgroundColor: value === duration ? 'rgba(255,255,255,0.95)' : 'rgba(0,0,0,0.55)' }}><Text className="text-xs font-bold" style={{ color: value === duration ? '#000000' : '#FFFFFF' }}>{value}s</Text></TouchableOpacity>)}</ScrollView></View> : null}
      </View>

      {asset ? <SafeAreaView edges={['bottom']} className="mt-auto gap-3 px-5 pb-4">
        <Input value={caption} onChangeText={setCaption} placeholder={translate('create.addACaptionOptional')} maxLength={500} editable={!pending} multiline scrollEnabled inputStyle={{ minHeight: 96, maxHeight: 148 }} containerClassName="rounded-2xl bg-black/60 p-1" helperText={`${caption.length}/500`} />
        <View className="rounded-2xl bg-black/60 px-3 py-2">
          <Text className="mb-2 text-xs font-bold text-white">{translate('create.captionStyle')}</Text>
          <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerClassName="gap-2">
            {fontOptions(translate).map((option) => <TouchableOpacity key={option.id} onPress={() => setCaptionStyle((current) => ({ ...current, font_family: option.id }))} className="rounded-full px-3 py-2" style={{ backgroundColor: captionStyle.font_family === option.id ? '#FFFFFF' : 'rgba(255,255,255,0.16)' }} accessibilityRole="button" accessibilityState={{ selected: captionStyle.font_family === option.id }}><Text className="text-xs font-bold" style={{ color: captionStyle.font_family === option.id ? '#000000' : '#FFFFFF' }}>{option.label}</Text></TouchableOpacity>)}
            <TouchableOpacity onPress={() => setCaptionStyle((current) => ({ ...current, bold: !current.bold }))} className="rounded-full px-3 py-2" style={{ backgroundColor: captionStyle.bold ? '#FFFFFF' : 'rgba(255,255,255,0.16)' }} accessibilityLabel={translate('create.bold')}><Text className="text-xs font-bold" style={{ color: captionStyle.bold ? '#000000' : '#FFFFFF' }}>B</Text></TouchableOpacity>
            <TouchableOpacity onPress={() => setCaptionStyle((current) => ({ ...current, italic: !current.italic }))} className="rounded-full px-3 py-2" style={{ backgroundColor: captionStyle.italic ? '#FFFFFF' : 'rgba(255,255,255,0.16)' }} accessibilityLabel={translate('create.italic')}><Text className="text-xs font-bold italic" style={{ color: captionStyle.italic ? '#000000' : '#FFFFFF' }}>I</Text></TouchableOpacity>
            <TouchableOpacity onPress={() => setCaptionStyle((current) => ({ ...current, underline: !current.underline }))} className="rounded-full px-3 py-2" style={{ backgroundColor: captionStyle.underline ? '#FFFFFF' : 'rgba(255,255,255,0.16)' }} accessibilityLabel={translate('create.underline')}><Text className="text-xs font-bold underline" style={{ color: captionStyle.underline ? '#000000' : '#FFFFFF' }}>U</Text></TouchableOpacity>
            <TouchableOpacity onPress={() => setCaptionStyle((current) => ({ ...current, strikethrough: !current.strikethrough }))} className="rounded-full px-3 py-2" style={{ backgroundColor: captionStyle.strikethrough ? '#FFFFFF' : 'rgba(255,255,255,0.16)' }} accessibilityLabel={translate('create.strikethrough')}><Text className="text-xs font-bold line-through" style={{ color: captionStyle.strikethrough ? '#000000' : '#FFFFFF' }}>S</Text></TouchableOpacity>
          </ScrollView>
        </View>
        {keyboardVisible ? <TouchableOpacity onPress={Keyboard.dismiss} className="self-end rounded-full bg-black/60 px-3 py-2" accessibilityRole="button" accessibilityLabel={translate('create.dismissKeyboard')}><Text className="text-xs font-bold text-white">{translate('create.dismissKeyboard')}</Text></TouchableOpacity> : null}
        <TouchableOpacity onPress={() => void publish()} disabled={pending} className="items-center rounded-full bg-[#EF4444] px-5 py-4" style={{ opacity: pending ? 0.65 : 1 }} accessibilityRole="button"><Text className="font-bold text-white">{pending ? pendingLabel : translate('create.shareToMyStory')}</Text></TouchableOpacity>
      </SafeAreaView> : null}

      {editingAsset ? <YeyamoImageFilterEditor asset={editingAsset} onCancel={() => setEditingAsset(null)} onConfirm={(filtered) => { setAsset(filtered); setEditingAsset(null); }} /> : null}
    </KeyboardAvoidingView>
  );
}
