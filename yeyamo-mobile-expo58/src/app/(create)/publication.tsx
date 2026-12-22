import { useMemo, useRef, useState } from 'react';
import { Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import * as ImagePicker from 'expo-image-picker';
import { Stack, useLocalSearchParams, useRouter } from 'expo-router';
import { Image } from 'expo-image';
import { useVideoPlayer, VideoView } from 'expo-video';
import { usePausableMediaPlayback } from '@/features/media/usePlaybackGate';
import { InlineErrorBanner } from '@/components/feedback/InlineErrorBanner';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { useYeyamoMediaPicker, YeyamoMediaPickerError } from '@/components/media/useYeyamoMediaPicker';
import { YeyamoImageFilterEditor } from '@/components/media/YeyamoImageFilterEditor';
import { AssociatePicker } from '@/components/post/AssociatePicker';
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

import { useSubmitChallenge } from '@/features/culture/culture.hooks';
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
/** C6c L1. Les types d'association que l'étape « Associer à » propose. */
type ReferenceSelection = { id: string; type: 'PLACE' | 'EVENT' | 'ARTWORK' | 'ARTISAN' | 'CULTURE_CHALLENGE'; title: string };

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
  const colors = useThemeStore((state) => state.colors);
  const { pickFromLibrary, captureFromCamera } = useYeyamoMediaPicker();
  const [media, setMedia] = useState<PublicationMediaDraft[]>(() => initial.media_assets ?? restoreMedia(initial.media_urls ?? [], initial.media_type ?? 'image'));
  const [editingAsset, setEditingAsset] = useState<PickedMediaAsset | null>(null);
  const [caption, setCaption] = useState(initial.caption ?? '');
  /**
   * CP 2.2. Le brouillon survit a un remontage de l'ecran.
   *
   * <p>La legende etait bien RESTAUREE au montage, mais elle n'etait jamais
   * ECRITE avant l'appui sur « Publier » : tout texte en cours disparaissait donc
   * si l'ecran etait remonte. Le choix de l'etape « Associer a » n'etait ni
   * ecrit ni restaure. Les deux le sont maintenant, a chaque changement.</p>
   */
  const [linkedTarget, setLinkedTarget] = useState<LinkedTarget | null>(() => {
    const saved = initial.association;
    if (!saved || (saved.kind !== 'PROVERB' && saved.kind !== 'RECIPE')) return null;
    return { id: saved.id, type: saved.kind as LinkedTarget['type'], title: saved.title };
  });
  /** C6c L1. L'élément associé qui n'est pas une cible culturelle. */
  const [reference, setReference] = useState<ReferenceSelection | null>(() => {
    const saved = initial.association;
    if (!saved || saved.kind === 'PROVERB' || saved.kind === 'RECIPE') return null;
    return { id: saved.id, type: saved.kind as ReferenceSelection['type'], title: saved.title };
  });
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
  /**
   * CP 2.2. La legende, ecrite au fil de la frappe.
   *
   * <p>Personne ne lit `publicationData` de facon reactive -- l'ecran le lit une
   * seule fois au montage, par `getState()` --, donc cette ecriture ne provoque
   * aucun rendu supplementaire. C'est le prix d'une frappe qui ne se perd pas.</p>
   */
  const changeCaption = (next: string) => {
    setCaption(next);
    persistDraft(media, next);
  };

  /** CP 2.2. Le choix de l'etape « Associer a », ecrit avec le brouillon. */
  const persistAssociation = (association: { kind: string; id: string; title: string } | null) => {
    setPublicationData({ association });
  };

  const invalidateAttempt = () => {
    attemptKey.current = null;
    autoRetried.current = false;
    setDraftId(null);
    setPublicationData({ idempotency_key: undefined, draft_post_id: undefined });
  };

  /**
   * CP 2.2. La mise a jour d'etat ne porte plus d'effet de bord.
   *
   * <p>`persistDraft` et `Alert.alert` etaient appeles DANS la fonction de mise a
   * jour passee a `setMedia`. React peut l'invoquer pendant un rendu, et plus
   * d'une fois : le brouillon etait donc ecrit depuis la phase de rendu, ce qui
   * declenche un rendu d'un autre composant pendant celui-ci, et l'alerte
   * pouvait s'afficher deux fois. La liste suivante est calculee ici, puis
   * ecrite -- une seule fois, apres le rendu.</p>
   */
  const addAssets = (assets: PickedMediaAsset[]) => {
    const selected = assets.map(toPublicationMedia);
    const next = [...media, ...selected].slice(0, MAX_MEDIA);
    if (media.length + selected.length > MAX_MEDIA) Alert.alert('Limite atteinte', `Une publication peut contenir au maximum ${MAX_MEDIA} médias.`);
    setMedia(next);
    persistDraft(next);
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
    // CP 2.2. Meme raison qu'`addAssets` : aucune ecriture depuis la phase de rendu.
    const next = media.filter((item) => item.uri !== uri);
    setMedia(next);
    persistDraft(next);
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
            ...(reference ? { reference_type: reference.type, reference_id: reference.id } : {}),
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

      <View className="mt-6"><Input label="Légende" value={caption} onChangeText={changeCaption} placeholder="Qu’avez-vous envie de partager ?" multiline maxLength={5000} blurOnSubmit={false} returnKeyType="default" helperText="Une publication nécessite un texte ou au moins un média." /></View>

      {/* C6c L1. L'étape « Associer à », qui remplace le sélecteur culturel :
          elle propose les mêmes proverbes et recettes, et y ajoute les types que
          le produit sait ouvrir — lieu, événement, œuvre, artisan, défi. Un
          proverbe et une recette restent envoyés comme CIBLE culturelle
          (`target_type`/`target_id`), les autres comme RÉFÉRENCE. */}
      <AssociatePicker
        selection={linkedTarget
          ? { kind: linkedTarget.type, id: linkedTarget.id, title: linkedTarget.title }
          : reference
          ? { kind: reference.type, id: reference.id, title: reference.title }
          : null}
        onChange={(selection) => {
          persistAssociation(selection);
          if (!selection) { setLinkedTarget(null); setReference(null); return; }
          if (selection.kind === 'PROVERB' || selection.kind === 'RECIPE') {
            setLinkedTarget({ id: selection.id, type: selection.kind, title: selection.title });
            setReference(null);
            return;
          }
          setReference({ id: selection.id, type: selection.kind as ReferenceSelection['type'], title: selection.title });
          setLinkedTarget(null);
        }}
      />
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
  // CP 1.2. Les commandes natives lancent la lecture ; le controleur l'arrete
  // quand on quitte l'ecran de creation, quand l'application passe en
  // arriere-plan, et des qu'un autre lecteur reclame la lecture.
  usePausableMediaPlayback(`create-publication:${uri}`, player);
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

