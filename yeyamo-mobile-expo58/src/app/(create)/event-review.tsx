import { useRef, useState } from 'react';
import { Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { Image } from 'expo-image';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { InlineErrorBanner } from '@/components/feedback/InlineErrorBanner';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useCreateStore } from '@/features/create/create.store';
import { useCountryStore } from '@/features/country/country.store';
import { eventsApi } from '@/features/events/events.api';
import type { Event } from '@/features/events/types';
import { postApi } from '@/features/post/post.api';
import { uploadWasCancelled } from '@/features/media/media.api';
import { toMediaFormData, type PickedMediaAsset } from '@/features/media/media.utils';
import { compressVideoForUpload } from '@/features/media/video-compression';
import { useVideoPlayer, VideoView } from 'expo-video';
import { usePausableMediaPlayback } from '@/features/media/usePlaybackGate';
import { useThemeStore } from '@/features/theme/theme.store';
import { getUserMessage } from '@/services/api/errors';
import { traceCreateRuntime } from '@/features/create/create.runtime-trace';
import { createIdempotencyKey } from '@/services/api/contracts';

function formatDateTime(date?: string, time?: string) {
  if (!date || !time) return 'À définir';
  const value = new Date(`${date}T${time}:00`);
  return Number.isNaN(value.getTime()) ? `${date} · ${time}` : `${value.toLocaleDateString('fr-FR', { day: 'numeric', month: 'long', year: 'numeric' })} · ${time}`;
}

export default function EventReviewScreen() {
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const eventForm = useCreateStore((state) => state.eventForm);
  const eventSettings = useCreateStore((state) => state.eventSettings);
  const countryCode = useCountryStore((state) => state.selectedCountryCode);
  const resetEventForm = useCreateStore((state) => state.resetEventForm);
  const setEventForm = useCreateStore((state) => state.setEventForm);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  /**
   * La progression du televersement de la couverture, de 0 a 1 (G1, R30).
   *
   * <p>`null` quand rien n'est en vol. Le mecanisme existait deja --
   * `uploadMediaFormData` accepte `onProgress` depuis la partie 5, et
   * `publication.tsx` comme `story.tsx` s'en servent -- mais cet ecran ne le
   * branchait pas : une video de trente secondes laissait un bouton fige
   * plusieurs minutes, sans rien dire.</p>
   */
  const [uploadRatio, setUploadRatio] = useState<number | null>(null);

  /** De quoi ANNULER un envoi en cours, et non seulement l'attendre. */
  const uploadAbort = useRef<AbortController | null>(null);
  const [createdEvent, setCreatedEvent] = useState<Event | null>(null);
  const [submissionKey, setSubmissionKey] = useState<string | null>(null);

  const submit = async () => {
    if (isSubmitting) return;
    const hasCustomLocation = eventForm.location_mode === 'CUSTOM_LOCATION';
    const latitude = Number(eventForm.latitude);
    const longitude = Number(eventForm.longitude);
    if (!eventForm.title || !eventForm.location || !eventForm.date || !eventForm.time || !eventForm.end_time || !eventForm.max_participants || !countryCode || (hasCustomLocation && (!Number.isFinite(latitude) || !Number.isFinite(longitude)))) {
      setError('Certaines informations de la sortie sont manquantes. Revenez à l’étape concernée pour les compléter.');
      return;
    }
    const startAt = new Date(`${eventForm.date}T${eventForm.time}:00`);
    const endAt = new Date(`${eventForm.date}T${eventForm.end_time}:00`);
    if (Number.isNaN(startAt.getTime()) || Number.isNaN(endAt.getTime()) || endAt <= startAt) {
      setError('Les horaires de la sortie ne sont pas valides.');
      return;
    }

    setError(null);
    setIsSubmitting(true);
    traceCreateRuntime('OUTING_CREATE_REQUEST', { flow: 'outing', hasCover: Boolean(eventForm.cover_image_url) });
    const idempotencyKey = submissionKey ?? createIdempotencyKey();
    setSubmissionKey(idempotencyKey);
    try {
      let coverMediaId = eventForm.cover_media_id ?? undefined;
      if (eventForm.cover_image_url) {
        if (eventForm.cover_media_uri !== eventForm.cover_image_url) coverMediaId = undefined;
        if (!coverMediaId) {
          /*
           * T2-D 4.1. La couverture peut être une VIDÉO.
           *
           * Le type et le nom de fichier étaient écrits en dur (`'image'`,
           * `'event-cover.jpg'`) : une vidéo serait partie annoncée comme une
           * image, et media-service l'aurait refusée sur son nombre magique.
           *
           * La compression passe par `compressVideoForUpload`, la même que pour
           * une publication : 720p, métadonnées retirées -- position GPS
           * comprise --, et les deux limites appliquées même sans module natif.
           */
          const mimeType = eventForm.cover_image_mime_type ?? 'image/jpeg';
          const isVideo = mimeType.startsWith('video/');
          const picked: PickedMediaAsset = {
            uri: eventForm.cover_image_url,
            type: isVideo ? 'video' : 'image',
            mimeType,
            fileName: isVideo ? 'event-cover.mp4' : 'event-cover.jpg',
            width: 0,
            height: 0,
          };
          const prepared = isVideo ? await compressVideoForUpload(picked, { flow: 'outing-cover' }) : picked;
          /*
           * G1 R30. La progression et l'annulation. Le controleur est cree ICI,
           * pour cet envoi : un nouvel essai en ouvre un neuf, et un controleur
           * deja annule ne bloque donc pas la tentative suivante.
           */
          const controller = new AbortController();
          uploadAbort.current = controller;
          setUploadRatio(0);
          try {
            coverMediaId = String((await postApi.uploadMedia(
              await toMediaFormData(prepared, 'outing'),
              (ratio) => setUploadRatio(ratio),
              undefined,
              controller.signal,
            )).data.id);
          } finally {
            uploadAbort.current = null;
            setUploadRatio(null);
          }
          setEventForm({ cover_media_id: coverMediaId, cover_media_uri: eventForm.cover_image_url });
        }
      }
      const created = await eventsApi.createEvent({
        ...(hasCustomLocation
          ? { locationName: eventForm.location, locationAddress: eventForm.location_address || eventForm.location, locationLatitude: latitude, locationLongitude: longitude, locationPlaceId: eventForm.location_place_id || undefined }
          : { placeId: eventForm.location }),
        title: eventForm.title,
        description: eventForm.description || undefined,
        coverMediaId,
        startAt: startAt.toISOString(),
        endAt: endAt.toISOString(),
        capacity: eventForm.max_participants,
        visibility: eventSettings.visibility === 'public' ? 'PUBLIC' : 'PRIVATE',
        allowUninvitedParticipants: eventSettings.allow_strangers,
        commentsParticipantsOnly: eventSettings.allow_comments_participants_only,
        showParticipants: eventSettings.show_participants_list,
        sharingEnabled: eventSettings.allow_share_outside,
        countryCode,
        socialDistribution: { publishToFeed: Boolean(eventForm.share_to_feed), publishToStory: Boolean(eventForm.share_to_story) },
        idempotencyKey,
      });
      setCreatedEvent(created);
      setSubmissionKey(null);
      traceCreateRuntime('OUTING_CREATE_RESPONSE', { flow: 'outing', outingId: created.id, status: created.status ?? 'UNKNOWN' });
      resetEventForm();
    } catch (submissionError) {
      /*
       * G1 R30. Une annulation demandee par la personne n'est pas une panne :
       * elle ne doit pas s'afficher en banniere rouge. `uploadWasCancelled`
       * reconnait la forme qu'`AbortController.abort()` produit a travers Axios.
       */
      if (uploadWasCancelled(submissionError)) {
        traceCreateRuntime('OUTING_COVER_UPLOAD_CANCELLED', { flow: 'outing' });
        return;
      }
      traceCreateRuntime('OUTING_CREATE_ERROR', { flow: 'outing', errorType: submissionError instanceof Error ? submissionError.name : 'UnknownError' });
      setError(getUserMessage(submissionError));
    } finally {
      setIsSubmitting(false);
    }
  };

  if (createdEvent) {
    return <YeyamoFormScreen><View className="flex-1 items-center justify-center px-6">
      <View className="w-full rounded-3xl border p-6" style={{ borderColor: colors.border, backgroundColor: colors.surface }}>
        <View className="items-center"><Icon name="checkmark-circle" size={40} color={colors.primary} /></View>
        <Text className="mt-4 text-center text-2xl font-extrabold" style={{ color: colors.text }}>{createdEvent.status === 'PUBLISHED' ? 'Sortie publiée' : 'Sortie soumise'}</Text>
        <Text className="mt-3 text-center text-sm leading-6" style={{ color: colors.textSecondary }}>{createdEvent.status === 'PUBLISHED' ? 'Votre sortie est maintenant disponible sur Yeyamo.' : 'Votre sortie est en attente de modération. Elle ne sera visible qu’après publication par le serveur.'}</Text>
        <Text className="mt-2 text-center text-xs" style={{ color: colors.textMuted }}>Statut serveur : {createdEvent.status ?? 'PENDING'}</Text>
        {createdEvent.social_distribution?.publishToFeed || createdEvent.social_distribution?.publishToStory ? <Text className="mt-2 text-center text-xs leading-5" style={{ color: colors.textMuted }}>La diffusion Feed/Story demandée reste en attente de la publication et de son traitement serveur.</Text> : null}
        <View className="mt-6 gap-3"><Button label="Voir la sortie" onPress={() => router.replace(`/(events)/${createdEvent.id}` as never)} /><Button label="Retour à Explorer" variant="secondary" onPress={() => router.replace('/(tabs)/explore')} /></View>
      </View>
    </View></YeyamoFormScreen>;
  }

  return <YeyamoFormScreen
    banner={<InlineErrorBanner message={error} onDismiss={() => setError(null)} onRetry={() => { setError(null); void submit(); }} />}
    footer={uploadRatio === null
      ? <YeyamoFormFooter onBack={() => router.back()} onContinue={() => void submit()} continueLabel="Créer la sortie" loading={isSubmitting} disabled={isSubmitting} />
      : (
        /*
         * G1 R30. Pendant l'envoi de la couverture, le pied dit OU on en est et
         * laisse sortir. Le pourcentage est arrondi : un chiffre qui bouge de
         * dixième en dixième ne se lit pas.
         */
        <View className="px-4 py-3">
          <Text className="mb-2 text-center text-sm" style={{ color: colors.textSecondary }}>
            {`Envoi de la couverture… ${Math.round(uploadRatio * 100)} %`}
          </Text>
          <Button
            label="Annuler l’envoi"
            variant="secondary"
            onPress={() => uploadAbort.current?.abort()}
          />
        </View>
      )}>
    <YeyamoFormProgress currentStep={5} totalSteps={5} label="Créer une sortie" />
    <YeyamoFormStep title="Vérifiez votre sortie" description="Vous pouvez revenir sur chaque section pour la modifier avant de créer la sortie.">
      <View className="gap-4">
        {/* T2-D 4.1. La couverture peut être une vidéo : un composant image
            n'en montrerait rien. Le fichier est encore local -- il n'est
            téléversé qu'à la création -- donc l'aperçu le lit tel quel. */}
        {eventForm.cover_image_url
          ? (eventForm.cover_image_mime_type ?? '').startsWith('video/')
            ? <CoverVideoPreview uri={eventForm.cover_image_url} />
            : <Image source={{ uri: eventForm.cover_image_url }} style={{ width: '100%', height: 180, borderRadius: 16 }} contentFit="cover" />
          : null}
        {/* Shown by the fixed InlineErrorBanner above the scroll area. */}
        <SummaryCard title="Activité" editLabel="Modifier l’activité" onPress={() => router.push('/(create)/event')}>
          <SummaryRow label="Titre" value={eventForm.title || '—'} /><SummaryRow label="Description" value={eventForm.description || 'Aucune description'} />
        </SummaryCard>
        <SummaryCard title="Lieu et horaire" editLabel="Modifier le lieu" onPress={() => router.push('/(create)/event-location')}>
          <SummaryRow label="Lieu" value={eventForm.location_label || eventForm.location || '—'} />
          <SummaryRow label="Adresse" value={eventForm.location_address || '—'} />
          <SummaryRow label="Début" value={formatDateTime(eventForm.date, eventForm.time)} />
          <SummaryRow label="Fin" value={formatDateTime(eventForm.date, eventForm.end_time)} />
        </SummaryCard>
        <SummaryCard title="Organisation" editLabel="Modifier l’organisation" onPress={() => router.push('/(create)/event-organization')}>
          <SummaryRow label="Participants" value={`${eventForm.max_participants ?? '—'} maximum`} />
          <SummaryRow label="Inscriptions" value={eventSettings.allow_strangers ? 'Ouvertes aux personnes non invitées' : 'Sur invitation'} />
        </SummaryCard>
        <SummaryCard title="Visibilité" editLabel="Modifier la visibilité" onPress={() => router.push('/(create)/event-settings')}>
          <SummaryRow label="Visibilité" value={eventSettings.visibility === 'public' ? 'Public' : 'Sur invitation'} />
          <SummaryRow label="Partage extérieur" value={eventSettings.allow_share_outside ? 'Autorisé' : 'Désactivé'} />
          {eventForm.share_to_feed || eventForm.share_to_story ? <Text className="mt-3 text-xs leading-5" style={{ color: colors.textSecondary }}>La diffusion demandée est transmise au serveur. Elle ne crée ni post ni Story localement et sera traitée après publication.</Text> : null}
        </SummaryCard>
      </View>
    </YeyamoFormStep>
  </YeyamoFormScreen>;
}

function SummaryCard({ title, editLabel, onPress, children }: { title: string; editLabel: string; onPress: () => void; children: React.ReactNode }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="rounded-2xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.surface }}>
    <View className="mb-3 flex-row items-center justify-between"><Text className="text-base font-bold" style={{ color: colors.text }}>{title}</Text><TouchableOpacity onPress={onPress} accessibilityRole="button" accessibilityLabel={editLabel}><Text className="text-sm font-semibold" style={{ color: colors.primary }}>Modifier</Text></TouchableOpacity></View>
    {children}
  </View>;
}

function SummaryRow({ label, value }: { label: string; value: string }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="mb-2"><Text className="text-xs" style={{ color: colors.textMuted }}>{label}</Text><Text className="text-sm" style={{ color: colors.text }}>{value}</Text></View>;
}

/**
 * L'aperçu d'une vidéo de couverture avant création (T2-D 4.1).
 *
 * <p>Le même que sur l'écran de saisie, et pour la même raison : un crochet ne
 * peut pas être conditionnel. CP 1.2 : la lecture passe par le contrôleur
 * unique, donc elle s'arrête en quittant l'écran.</p>
 */
function CoverVideoPreview({ uri }: { uri: string }) {
  const player = useVideoPlayer(uri, (current) => { current.pause(); });
  usePausableMediaPlayback(`create-event-review-cover:${uri}`, player);
  return (
    <View className="overflow-hidden" style={{ borderRadius: 16 }}>
      <VideoView player={player} style={{ width: '100%', height: 180 }} contentFit="cover" nativeControls accessibilityLabel="Aperçu de la vidéo de couverture" />
    </View>
  );
}
