import { useMemo, useRef, useState } from 'react';
import { Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import * as ImagePicker from 'expo-image-picker';
import { Stack, useLocalSearchParams, useRouter } from 'expo-router';
import { Image } from 'expo-image';
import { useVideoPlayer, VideoView } from 'expo-video';
import { InlineErrorBanner } from '@/components/feedback/InlineErrorBanner';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { useYeyamoMediaPicker, YeyamoMediaPickerError } from '@/components/media/useYeyamoMediaPicker';
import { YeyamoImageFilterEditor } from '@/components/media/YeyamoImageFilterEditor';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { Input } from '@/components/ui/Input';
import { useCreateStore } from '@/features/create/create.store';
import type { PublicationMediaDraft } from '@/features/create/types';
import {
  isVideoAsset,
  shrinkImageForUpload,
  toMediaFormData,
  MAX_VIDEO_UPLOAD_BYTES,
  type PickedMediaAsset,
} from '@/features/media/media.utils';
import {
  VIDEO_TOO_LONG_MESSAGE,
  VideoLimitError,
  compressVideoForUpload,
} from '@/features/media/video-compression';
import { mediaUploadTimeoutMs } from '@/features/media/media.api';
import { useCreateDraft, usePublishDraft, useUploadMedia } from '@/features/post/usePost';
import { PostPublicationError } from '@/features/post/post.api';
import { createIdempotencyKey } from '@/services/api/contracts';

import { useCultureContents, useSubmitChallenge } from '@/features/culture/culture.hooks';
import { useThemeStore } from '@/features/theme/theme.store';
import { getUserMessage, normalizeApiError } from '@/services/api/errors';

const MAX_MEDIA = 10; // PostRequest.mediaIds is @Size(max = 10).

/** La duree maximale d'une video, cote serveur comme cote selection. */
const MAX_VIDEO_SECONDS = 60;

/** Le delai avant l'unique nouvel essai automatique (R1). */
const AUTO_RETRY_DELAY_MS = 2_000;

/**
 * Les echecs qui valent un nouvel essai automatique.
 *
 * <p>Jamais un 4xx : une requete refusee pour son contenu le sera autant la seconde
 * fois, et reessayer ne ferait que retarder le message utile.</p>
 */
const RETRYABLE = new Set(['network', 'timeout', 'service_unavailable']);

type Failure = { phase: 'picker' | 'upload' | 'create' | 'publish' | 'challenge'; message: string } | null;

/** Short lead-in per phase, so the banner says which step failed. */
function failureTitle(phase: NonNullable<Failure>['phase']): string {
  switch (phase) {
    case 'picker': return '';
    case 'upload': return 'La publication n’a pas pu être envoyée. Votre contenu est conservé.';
    case 'publish': return 'Publication finale impossible.';
    case 'challenge': return 'Challenge non mis à jour.';
    default: return 'La publication n’a pas pu être envoyée. Votre contenu est conservé.';
  }
}
type LinkedTarget = { id: string; type: 'PROVERB' | 'RECIPE'; title: string };

function toPublicationMedia(asset: PickedMediaAsset): PublicationMediaDraft {
  return {
    uri: asset.uri,
    type: isVideoAsset(asset) ? 'video' : 'image',
    mimeType: asset.mimeType,
    fileName: asset.fileName,
    width: asset.width,
    height: asset.height,
    duration: asset.duration,
    fileSize: asset.fileSize,
  };
}

function restoreMedia(urls: string[], type: 'image' | 'video' | 'carousel'): PublicationMediaDraft[] {
  return urls.map((uri) => ({ uri, type: type === 'video' ? 'video' : 'image', width: 0, height: 0 }));
}

export default function CreatePublicationScreen() {
  const router = useRouter();
  const { challengeId } = useLocalSearchParams<{ challengeId?: string }>();
  const initial = useRef(useCreateStore.getState().publicationData).current;
  const setPublicationData = useCreateStore((state) => state.setPublicationData);
  const resetPublicationData = useCreateStore((state) => state.resetPublicationData);
  const uploadMedia = useUploadMedia();
  const createDraft = useCreateDraft();
  const publishDraft = usePublishDraft();
  const submitChallenge = useSubmitChallenge();
  const proverbs = useCultureContents({ type: 'PROVERB', size: 20 });
  const recipes = useCultureContents({ type: 'RECIPE', size: 20 });
  const colors = useThemeStore((state) => state.colors);
  const { pickFromLibrary, captureFromCamera } = useYeyamoMediaPicker();
  const [media, setMedia] = useState<PublicationMediaDraft[]>(() => initial.media_assets ?? restoreMedia(initial.media_urls ?? [], initial.media_type ?? 'image'));
  const [editingAsset, setEditingAsset] = useState<PickedMediaAsset | null>(null);
  const [caption, setCaption] = useState(initial.caption ?? '');
  const [linkedTarget, setLinkedTarget] = useState<LinkedTarget | null>(null);
  const [culturePickerVisible, setCulturePickerVisible] = useState(false);
  const [uploadedIds, setUploadedIds] = useState<Record<string, string>>(initial.uploaded_media_ids ?? {});
  const [failure, setFailure] = useState<Failure>(null);
  const [isPublishing, setIsPublishing] = useState(false);
  /** La progression du televersement, par URI locale, de 0 a 1. */
  const [progress, setProgress] = useState<Record<string, number>>({});
  /**
   * La phase en cours pour chaque media : preparation (compression) ou envoi.
   *
   * <p>Deux phases, deux libelles, parce qu'elles n'ont pas la meme duree ni la
   * meme cause : « Preparation de la video... » n'utilise pas le reseau, et une
   * coupure pendant cette phase-la ne veut rien dire.</p>
   */
  const [phase, setPhase] = useState<Record<string, 'preparing' | 'uploading'>>({});
  /**
   * Les videos DEJA compressees, par URI d'origine (C3 M2.3).
   *
   * <p>Une reference et non un etat : un nouvel essai ne doit pas attendre un
   * rendu pour retrouver le fichier. Sans cela, chaque « Reessayer » recompressait
   * la meme video -- le travail le plus long du parcours, refait pour rien, et sur
   * une batterie de telephone.</p>
   */
  const compressed = useRef<Record<string, PickedMediaAsset>>({});
  /**
   * Le brouillon deja cree cote serveur.
   *
   * <p>Conserve dans l'etat ET dans `useCreateStore` : « Reessayer » reprend a
   * l'etape qui a echoue, et ne recree jamais un brouillon qui existe. Sans cela, un
   * echec a `/publish` produisait deux publications pour un seul appui.</p>
   */
  const [draftId, setDraftId] = useState<string | null>(initial.draft_post_id ?? null);
  /**
   * La cle d'idempotence de la tentative en cours.
   *
   * <p>Une seule par appui sur « Publier », reutilisee par tous ses nouveaux essais.
   * Renouvelee seulement quand la personne modifie son contenu : ce n'est alors plus
   * la meme publication.</p>
   */
  const attemptKey = useRef<string | null>(initial.idempotency_key ?? null);
  /** Un seul nouvel essai automatique par appui. */
  const autoRetried = useRef(false);
  const mediaType = useMemo<'image' | 'video' | 'carousel'>(() => media.length > 1 ? 'carousel' : media[0]?.type === 'video' ? 'video' : 'image', [media]);

  const persistDraft = (nextMedia = media, nextCaption = caption, extra: Record<string, unknown> = {}) => {
    setPublicationData({ media_urls: nextMedia.map((item) => item.uri), media_assets: nextMedia, media_type: nextMedia.length > 1 ? 'carousel' : nextMedia[0]?.type === 'video' ? 'video' : 'image', caption: nextCaption, ...extra });
  };

  /**
   * Le contenu a change : la tentative en cours ne le decrit plus.
   *
   * <p>La cle et le brouillon sont abandonnes, parce que rejouer la cle rendrait
   * l'ancien brouillon -- avec l'ancien texte et les anciens medias. Le brouillon
   * laisse derriere n'est pas publie et ne se voit nulle part.</p>
   */
  const invalidateAttempt = () => {
    attemptKey.current = null;
    autoRetried.current = false;
    setDraftId(null);
    setPublicationData({ idempotency_key: undefined, draft_post_id: undefined });
  };

  const addAssets = (assets: PickedMediaAsset[]) => {
    const selected = assets.map(toPublicationMedia);
    setMedia((current) => {
      const next = [...current, ...selected].slice(0, MAX_MEDIA);
      if (current.length + selected.length > MAX_MEDIA) Alert.alert('Limite atteinte', `Une publication peut contenir au maximum ${MAX_MEDIA} médias.`);
      persistDraft(next);
      return next;
    });
    setFailure(null);
    invalidateAttempt();
  };

  /**
   * Refuse une vidéo que le serveur refuserait, ou qui ne passerait pas.
   *
   * <p>`videoMaxDuration` n'est honoré que par la caméra ; une vidéo prise dans la
   * galerie doit donc être vérifiée après coup. Mieux vaut le dire ici que laisser
   * téléverser 80 Mo pour finir sur un 413.</p>
   */
  const rejectUnusableVideo = (assets: PickedMediaAsset[]): string | null => {
    for (const asset of assets) {
      if (!isVideoAsset(asset)) continue;
      const seconds = asset.duration == null ? null : Math.round(asset.duration / 1000);
      if (seconds != null && seconds > MAX_VIDEO_SECONDS) {
        // C3 M2.1. Le message exact de la consigne, suivi de la duree mesuree :
        // la regle d'abord, la raison du refus ensuite.
        return `${VIDEO_TOO_LONG_MESSAGE} Celle-ci en dure ${seconds}.`;
      }
      if (typeof asset.fileSize === 'number' && asset.fileSize > MAX_VIDEO_UPLOAD_BYTES) {
        const megabytes = Math.round(asset.fileSize / 1024 / 1024);
        return `Cette vidéo pèse ${megabytes} Mo. La limite est de ${MAX_VIDEO_UPLOAD_BYTES / 1024 / 1024} Mo.`;
      }
    }
    return null;
  };

  const selectMedia = async (kind: 'images' | 'videos' | 'mixed') => {
    try {
      const result = await pickFromLibrary({
        mediaTypes: kind === 'mixed' ? ['images', 'videos'] : [kind],
        allowsMultipleSelection: true,
        selectionLimit: MAX_MEDIA,
        quality: 0.9,
        // Honoré par la galerie sur Android ; sur iOS la durée est vérifiée après
        // coup par `rejectUnusableVideo`, parce que cette option n'y vaut que
        // pour la caméra.
        videoMaxDuration: MAX_VIDEO_SECONDS,
        videoQuality: ImagePicker.UIImagePickerControllerQualityType.Medium,
      });
      if (!result.cancelled) {
        const refusal = rejectUnusableVideo(result.assets);
        if (refusal) {
          setFailure({ phase: 'picker', message: refusal });
          return;
        }
        if (kind === 'images' && result.assets.length === 1) setEditingAsset(result.assets[0]);
        else addAssets(result.assets);
      }
    } catch (error) {
      const message = error instanceof YeyamoMediaPickerError ? error.message : 'Le sélecteur de médias ne peut pas être ouvert pour le moment.';
      setFailure({ phase: 'picker', message });
    }
  };

  const captureMedia = async (kind: 'photo' | 'video') => {
    try {
      const result = await captureFromCamera(kind, {
        allowsEditing: kind === 'photo',
        quality: 0.9,
        videoMaxDuration: MAX_VIDEO_SECONDS,
        // Qualité moyenne : une minute en haute définition dépasse la limite de
        // 50 Mo, et l'appareil n'offre aucun moyen de la réduire ensuite.
        videoQuality: ImagePicker.UIImagePickerControllerQualityType.Medium,
      });
      if (!result.cancelled) {
        const refusal = rejectUnusableVideo(result.assets);
        if (refusal) {
          setFailure({ phase: 'picker', message: refusal });
          return;
        }
        if (kind === 'photo' && result.assets[0]) setEditingAsset(result.assets[0]);
        else addAssets(result.assets);
      }
    } catch (error) {
      const message = error instanceof YeyamoMediaPickerError ? error.message : 'L’appareil photo ne peut pas être ouvert pour le moment.';
      setFailure({ phase: 'picker', message });
    }
  };

  const chooseCameraMode = () => Alert.alert('Caméra', 'Que souhaitez-vous capturer ?', [
    { text: 'Annuler', style: 'cancel' },
    { text: 'Photo', onPress: () => void captureMedia('photo') },
    { text: 'Vidéo', onPress: () => void captureMedia('video') },
  ]);

  const removeMedia = (uri: string) => {
    setMedia((current) => {
      const next = current.filter((item) => item.uri !== uri);
      persistDraft(next);
      return next;
    });
    invalidateAttempt();
    setUploadedIds((current) => {
      const next = { ...current };
      delete next[uri];
      return next;
    });
  };

  /**
   * Publie, en trois etapes reprenables.
   *
   * <p>Chaque etape est sautee si elle a deja abouti : un media deja envoye n'est pas
   * renvoye, un brouillon deja cree n'est pas recree. C'est ce qui rend
   * « Reessayer » sans danger -- avant R1, un echec a `/publish` produisait deux
   * publications pour un seul appui sur « Publier ».</p>
   *
   * <p>Une video en `PROCESSING` ne retarde rien : content-service ne verifie pas les
   * medias a la creation, et la vignette apparait dans le Feed des qu'elle est
   * prete.</p>
   */
  const handlePublish = async (automatic = false) => {
    const trimmedCaption = caption.trim();
    if (!trimmedCaption && media.length === 0) {
      setFailure({ phase: 'create', message: 'Ajoutez un texte ou au moins un média avant de publier.' });
      return;
    }
    if (isPublishing) return;
    if (!automatic) autoRetried.current = false;
    setFailure(null);
    setIsPublishing(true);

    // Une cle par appui, reutilisee par ses nouveaux essais.
    if (!attemptKey.current) attemptKey.current = createIdempotencyKey();
    const key = attemptKey.current;
    persistDraft(media, trimmedCaption, { idempotency_key: key });

    const resolvedIds = { ...uploadedIds };
    try {
      // ---- 1. Les medias, un par un, en sautant ceux deja envoyes ----------
      for (const [index, asset] of media.entries()) {
        if (resolvedIds[asset.uri]) continue;
        try {
          // Reduite a 2048 px et reencodee en JPEG pour une photo ; compressee en
          // 720p H.264 pour une video. Dans les deux cas : transfert plus court,
          // moins de pression memoire sur media-service, et metadonnees retirees.
          let prepared: PickedMediaAsset;
          if (!isVideoAsset(asset)) {
            prepared = await shrinkImageForUpload(asset as PickedMediaAsset, 'publication');
          } else if (compressed.current[asset.uri]) {
            // C3 M2.3. Deja compressee a l'essai precedent : on renvoie le MEME
            // fichier, sans refaire le travail.
            prepared = compressed.current[asset.uri];
          } else {
            setPhase((current) => ({ ...current, [asset.uri]: 'preparing' }));
            prepared = await compressVideoForUpload(asset as PickedMediaAsset, {
              flow: 'publication',
              onProgress: (ratio) => setProgress((current) => ({ ...current, [asset.uri]: ratio })),
            });
            compressed.current[asset.uri] = prepared;
          }
          setPhase((current) => ({ ...current, [asset.uri]: 'uploading' }));
          setProgress((current) => ({ ...current, [asset.uri]: 0 }));
          const uploaded = await uploadMedia.mutateAsync({
            formData: await toMediaFormData(prepared, 'publication', index),
            onProgress: (ratio) => setProgress((current) => ({ ...current, [asset.uri]: ratio })),
            timeoutMs: mediaUploadTimeoutMs(prepared.fileSize ?? asset.fileSize),
          });
          resolvedIds[asset.uri] = String(uploaded.data.id);
          setUploadedIds((current) => ({ ...current, [asset.uri]: String(uploaded.data.id) }));
          setProgress((current) => ({ ...current, [asset.uri]: 1 }));
          persistDraft(media, trimmedCaption, { uploaded_media_ids: resolvedIds, idempotency_key: key });
        } catch (error) {
          // Une limite franchie (60 s, 30 Mo) n'est pas une panne : la reessayer
          // donnerait le meme refus. Le message est deja ecrit pour la personne.
          if (error instanceof VideoLimitError) {
            setFailure({ phase: 'upload', message: error.message });
            return;
          }
          if (scheduleAutomaticRetry(error, automatic)) return;
          setFailure({ phase: 'upload', message: `Média ${index + 1} : ${getUserMessage(error)}` });
          return;
        }
      }

      // ---- 2. Le brouillon, une seule fois -------------------------------
      let postId = draftId;
      if (!postId) {
        postId = await createDraft.mutateAsync({
          payload: {
            type: mediaType,
            caption: trimmedCaption || undefined,
            media_ids: media.map((asset) => resolvedIds[asset.uri]),
            ...(linkedTarget ? { target_type: linkedTarget.type, target_id: linkedTarget.id } : {}),
          },
          idempotencyKey: key,
        });
        setDraftId(postId);
        persistDraft(media, trimmedCaption, {
          draft_post_id: postId, uploaded_media_ids: resolvedIds, idempotency_key: key,
        });
      }

      // ---- 3. La publication, idempotente cote serveur --------------------
      if (!postId) throw new Error('Le brouillon n’a pas d’identifiant.');
      const published = await publishDraft.mutateAsync(postId);

      if (challengeId) {
        try {
          await submitChallenge.mutateAsync({ id: challengeId, postId: String(published.data.id) });
        } catch (error) {
          setFailure({ phase: 'challenge', message: `La publication est bien envoyée. ${getUserMessage(error)}` });
          return;
        }
      }
      resetPublicationData();
      attemptKey.current = null;
      setDraftId(null);
      Alert.alert('Publication envoyée', 'Votre publication est maintenant visible dans le Feed.', [{ text: 'Voir le Feed', onPress: () => router.replace('/(tabs)') }]);
    } catch (error) {
      const cause = error instanceof PostPublicationError ? error.cause : error;
      if (scheduleAutomaticRetry(cause, automatic)) return;
      if (error instanceof PostPublicationError) {
        setFailure({ phase: error.phase, message: getUserMessage(error.cause) });
      } else {
        setFailure({ phase: 'create', message: getUserMessage(error) });
      }
    } finally {
      setIsPublishing(false);
    }
  };

  /**
   * Programme l'unique nouvel essai automatique, et dit s'il a ete programme.
   *
   * <p>Une seule fois par appui, apres deux secondes, avec la <strong>meme</strong>
   * cle -- et seulement sur une erreur reseau, un delai depasse ou un 503. Jamais sur
   * un 4xx : la seconde tentative echouerait de la meme facon, et la personne
   * attendrait deux secondes pour rien.</p>
   */
  const scheduleAutomaticRetry = (error: unknown, alreadyAutomatic: boolean): boolean => {
    if (alreadyAutomatic || autoRetried.current) return false;
    const normalized = normalizeApiError(error);
    if (!normalized.kind || !RETRYABLE.has(normalized.kind)) return false;
    autoRetried.current = true;
    setFailure({ phase: 'upload', message: 'Connexion instable. Nouvelle tentative…' });
    setIsPublishing(false);
    setTimeout(() => { void handlePublish(true); }, AUTO_RETRY_DELAY_MS);
    return true;
  };

  return <YeyamoFormScreen
    banner={<InlineErrorBanner
      message={failure
        ? failure.phase === 'picker'
          ? failure.message
          : `${failureTitle(failure.phase)} ${failure.message}`.trim()
        : null}
      onDismiss={() => setFailure(null)}
      // « Reessayer » reutilise la meme cle et reprend a l'etape qui a echoue.
      onRetry={failure && failure.phase !== 'picker' ? () => { setFailure(null); void handlePublish(); } : undefined}
    />}
    footer={<View className="px-4 py-3"><Button label="Publier" onPress={() => void handlePublish()} isLoading={isPublishing} disabled={isPublishing} /></View>}>
    <Stack.Screen options={{ headerShown: true, headerStyle: { backgroundColor: colors.background }, headerTintColor: colors.text, title: 'Nouvelle publication', headerLeft: () => <TouchableOpacity onPress={() => router.back()} className="ml-3 h-11 w-11 items-center justify-center" accessibilityLabel="Fermer"><Icon name="close" size={24} color={colors.text} /></TouchableOpacity> }} />
    <View className="px-4 py-5">
      <Text className="text-xl font-extrabold" style={{ color: colors.text }}>Partagez avec Yeyamo</Text>
      <Text className="mt-1 text-sm leading-5" style={{ color: colors.textSecondary }}>Un texte, une photo, une vidéo — ou les deux. Les médias ne sont publiés qu’après confirmation du serveur.</Text>
      {/* The failure is shown by the fixed InlineErrorBanner above the scroll
          area: inside this ScrollView it could be pushed out of sight or under
          the keyboard, which is how it ended up invisible (RAPPORT_14 S7). */}

      <View className="mt-5 gap-3">
        {media.length ? <MediaPreview asset={media[0]} /> : <TouchableOpacity onPress={() => void selectMedia('mixed')} className="h-56 items-center justify-center rounded-2xl border border-dashed px-8" style={{ borderColor: colors.border, backgroundColor: colors.surface }} accessibilityRole="button" accessibilityLabel="Ajouter une photo ou une vidéo"><Icon name="images-outline" size={48} color={colors.textMuted} /><Text className="mt-3 text-center text-sm font-semibold" style={{ color: colors.text }}>Ajouter une photo ou une vidéo</Text><Text className="mt-1 text-center text-xs" style={{ color: colors.textSecondary }}>Facultatif : vous pouvez aussi publier uniquement du texte.</Text></TouchableOpacity>}
        {media.length ? <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ gap: 10 }}><TouchableOpacity onPress={() => void selectMedia('mixed')} className="h-20 w-20 items-center justify-center rounded-xl border border-dashed" style={{ borderColor: colors.border, backgroundColor: colors.surface }} accessibilityLabel="Ajouter un média"><Icon name="add" size={28} color={colors.primary} /></TouchableOpacity>{media.map((asset) => <MediaTile key={asset.uri} asset={asset} progress={isPublishing ? progress[asset.uri] : undefined} phase={isPublishing ? phase[asset.uri] : undefined} sent={Boolean(uploadedIds[asset.uri])} onRemove={() => removeMedia(asset.uri)} />)}</ScrollView> : null}
        <View className="flex-row gap-3"><View className="flex-1"><Button label="Photo" variant="secondary" size="sm" onPress={() => void selectMedia('images')} /></View><View className="flex-1"><Button label="Vidéo" variant="secondary" size="sm" onPress={() => void selectMedia('videos')} /></View><View className="flex-1"><Button label="Caméra" variant="secondary" size="sm" onPress={chooseCameraMode} /></View></View>
      </View>

      <View className="mt-6"><Input label="Légende" value={caption} onChangeText={setCaption} placeholder="Qu’avez-vous envie de partager ?" multiline maxLength={5000} blurOnSubmit={false} returnKeyType="default" helperText="Une publication nécessite un texte ou au moins un média." /></View>

      <View className="mt-5"><TouchableOpacity onPress={() => setCulturePickerVisible((visible) => !visible)} className="flex-row items-center justify-between rounded-xl border px-4 py-3" style={{ backgroundColor: colors.surface, borderColor: colors.border }} accessibilityRole="button" accessibilityLabel="Associer un contenu culturel"><View className="flex-1"><Text className="text-sm font-semibold" style={{ color: colors.text }}>Contenu culturel (facultatif)</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{linkedTarget ? linkedTarget.title : 'Associer un proverbe ou une recette réelle'}</Text></View><Icon name={culturePickerVisible ? 'chevron-up' : 'chevron-down'} size={18} color={colors.textSecondary} /></TouchableOpacity>{culturePickerVisible ? <View className="mt-2 rounded-xl border p-3" style={{ borderColor: colors.border, backgroundColor: colors.elevated }}><CultureOptions title="Proverbes" items={proverbs.data?.content ?? []} type="PROVERB" selected={linkedTarget?.id} onSelect={(target) => { setLinkedTarget(target); setCulturePickerVisible(false); }} />
{/* C6b E1. Un ESPACE separait ces deux elements sur la meme ligne. JSX ne
    supprime un blanc que s'il contient un retour a la ligne : celui-ci
    restait un enfant texte " " dans une <View>, et React Native levait
    « Text strings must be rendered within a <Text> component » des
    l'ouverture du selecteur culturel. */}
<CultureOptions title="Recettes" items={recipes.data?.content ?? []} type="RECIPE" selected={linkedTarget?.id} onSelect={(target) => { setLinkedTarget(target); setCulturePickerVisible(false); }} />{proverbs.isLoading || recipes.isLoading ? <Text className="mt-3 text-xs" style={{ color: colors.textSecondary }}>Chargement des contenus culturels…</Text> : null}{linkedTarget ? <TouchableOpacity onPress={() => setLinkedTarget(null)} className="mt-3 self-start"><Text className="text-sm font-semibold" style={{ color: colors.primary }}>Retirer l’association</Text></TouchableOpacity> : null}</View> : null}</View>
    </View>
    {editingAsset ? <YeyamoImageFilterEditor asset={editingAsset} onCancel={() => setEditingAsset(null)} onConfirm={(filtered) => { addAssets([filtered]); setEditingAsset(null); }} /> : null}
  </YeyamoFormScreen>;
}

function MediaPreview({ asset }: { asset: PublicationMediaDraft }) {
  if (asset.type === 'video') return <VideoPreview uri={asset.uri} height={280} />;
  return <Image source={{ uri: asset.uri }} style={{ width: '100%', height: 280, borderRadius: 16 }} contentFit="cover" accessibilityLabel="Aperçu de l’image" />;
}

function VideoPreview({ uri, height }: { uri: string; height: number }) {
  const player = useVideoPlayer(uri, (current) => { current.pause(); });
  return <View className="overflow-hidden rounded-2xl"><VideoView player={player} style={{ width: '100%', height }} contentFit="cover" nativeControls /><View className="absolute left-3 top-3 rounded-full px-3 py-1" style={{ backgroundColor: 'rgba(0,0,0,0.65)' }} pointerEvents="none"><Text className="text-xs font-bold text-white">VIDÉO</Text></View></View>;
}

/**
 * Une vignette de la sélection, avec l'état de son envoi.
 *
 * <p>La progression est affichée par média et non globalement : avec dix photos, une
 * barre unique ne dit pas si l'envoi avance ou s'il est bloqué sur la troisième.</p>
 */
function MediaTile({ asset, progress, phase, sent, onRemove }: {
  asset: PublicationMediaDraft;
  progress?: number;
  /** C3 M2.1. `preparing` = compression locale ; `uploading` = transfert reseau. */
  phase?: 'preparing' | 'uploading';
  sent?: boolean;
  onRemove: () => void;
}) {
  const colors = useThemeStore((state) => state.colors);
  const percent = progress == null ? null : Math.round(progress * 100);
  return <View className="relative"><View className="h-20 w-20 overflow-hidden rounded-xl" style={{ backgroundColor: colors.elevated }}>{asset.type === 'video' ? <View className="flex-1 items-center justify-center"><Icon name="videocam" size={28} color={colors.primary} /><Text className="mt-1 text-[9px] font-bold" style={{ color: colors.text }}>VIDÉO</Text></View> : <Image source={{ uri: asset.uri }} style={{ width: '100%', height: '100%' }} contentFit="cover" />}
    {/* Pendant l'envoi : le pourcentage par-dessus la vignette, et une coche
        quand le serveur a confirmé ce média. */}
    {sent ? <View className="absolute right-1 top-1 h-5 w-5 items-center justify-center rounded-full" style={{ backgroundColor: '#22C55E' }}><Icon library="feather" name="check" size={12} color="#FFFFFF" /></View> : null}
    {!sent && percent != null ? <View className="absolute inset-0 items-center justify-center px-1" style={{ backgroundColor: 'rgba(0,0,0,0.55)' }}><Text className="text-xs font-extrabold text-white">{percent} %</Text><Text className="mt-0.5 text-center text-[8px] font-bold text-white">{phase === 'preparing' ? 'PRÉPARATION' : 'ENVOI'}</Text></View> : null}
  </View>{sent ? null : <TouchableOpacity onPress={onRemove} className="absolute -right-2 -top-2 h-7 w-7 items-center justify-center rounded-full" style={{ backgroundColor: colors.primary }} accessibilityLabel="Retirer ce média"><Icon name="close" size={16} color="#FFFFFF" /></TouchableOpacity>}</View>;
}

function CultureOptions({ title, items, type, selected, onSelect }: { title: string; items: { id: string; slug: string }[]; type: LinkedTarget['type']; selected?: string; onSelect: (target: LinkedTarget) => void }) {
  const colors = useThemeStore((state) => state.colors);
  if (!items.length) return null;
  return <View className="mt-3"><Text className="text-xs font-bold" style={{ color: colors.textSecondary }}>{title.toUpperCase()}</Text>{items.map((item) => <TouchableOpacity key={item.id} onPress={() => onSelect({ id: item.id, type, title: item.slug })} className="mt-2 rounded-lg px-3 py-2" style={{ backgroundColor: selected === item.id ? colors.primary : colors.surface }}><Text numberOfLines={1} style={{ color: selected === item.id ? '#FFFFFF' : colors.text }}>{item.slug}</Text></TouchableOpacity>)}</View>;
}
