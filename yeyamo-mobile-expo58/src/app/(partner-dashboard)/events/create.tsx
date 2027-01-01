import { useTypedT } from '@/features/language/useT';
import { useEffect, useMemo, useState } from 'react';
import { ActivityIndicator, Alert, KeyboardAvoidingView, Platform, ScrollView, Switch, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { DateTimeField } from '@/components/ui/DateTimeField';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { useDiscardGuard } from '@/features/navigation/use-discard-guard';
import { DuplicatePlacePanel, PlacePicker, type PlaceSelection } from '@/components/partner-shared/PlacePicker';
import { TicketTypeSheet } from '@/components/partner-events/TicketTypeSheet';
import { PhotosEditor } from '@/components/partner-shared/PhotosEditor';
import { EventPreview } from '@/components/partner-events/EventPreview';
import { EventTeamInvite } from '@/components/partner-events/EventTeamInvite';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import {
  usePartnerEvent,
  useCreatePartnerEvent,
  usePublishPartnerEvent,
  useUpdatePartnerEvent,
} from '@/features/partner-events/usePartnerEvents';
import { useCreateTicketType, useTicketFees, useTicketTypes } from '@/features/partner-events/useTicketTypes';
import { DEFAULT_FEE_SCHEDULE } from '@/features/partner-shared/fees';
import { placeLookupApi, DUPLICATE_RADIUS_KM, type PlaceCandidate } from '@/features/partner-shared/places-lookup';
import {
  defaultEndFrom,
  doualaDatePart,
  doualaTimePart,
  doualaToIso,
  formatPrice,
} from '@/features/partner-shared/douala-time';
import { pickEventMedia, readyMediaIds, uploadEventPhoto, uploadEventVideo, type EventMediaKind, type EventPhoto, type PhotoSource } from '@/features/partner-shared/media-photos';
import { useYeyamoMediaPicker } from '@/components/media/useYeyamoMediaPicker';
import { PARTNER_EVENT_LIMITS } from '@/features/partner-events/partner-events.types';
import { getUserMessage, normalizeApiError } from '@/services/api/errors';
import type { PartnerEventInput, PartnerEventUpdateInput, TicketTypeInput } from '@/features/partner-events/partner-events.types';

/*
 * H2 1.4. Une étape « Équipe » s'intercale AVANT l'aperçu.
 *
 * Pourquoi là et pas ailleurs : l'affectation se fait sur l'identifiant de
 * l'événement, qui n'existe qu'à partir de l'étape 2 — le brouillon est
 * enregistré en quittant « Date et lieu ». Et pourquoi avant la publication :
 * l'organisateur compose son équipe pendant qu'il prépare son événement, pas en
 * revenant dans un tableau de bord après coup. L'étape est facultative, elle ne
 * conditionne jamais la publication, et un échec d'invitation n'y empêche ni de
 * continuer ni de publier.
 */
const TOTAL_STEPS = 6;
function getStepTitles(translate: ReturnType<typeof useTypedT>) {
  return [translate('support.information'), translate('partner.dateAndPlace'), translate('events.tickets'), translate('partner.photosOrVideo'), translate('partner.team'), translate('partner.previewAndPublish')];
}

export default function CreatePartnerEventScreen() {
  const translate = useTypedT();
  const STEP_TITLES = getStepTitles(translate);
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const profile = usePartnerProfile();
  const fees = useTicketFees();
  const resumed = useLocalSearchParams<{ eventId?: string }>().eventId ?? '';

  const [step, setStep] = useState(1);
  const [eventId, setEventId] = useState(resumed);
  const [failure, setFailure] = useState<string | null>(null);
  const [retryable, setRetryable] = useState(false);

  // Étape 1
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');

  // Étape 2
  const [startDate, setStartDate] = useState('');
  const [startTime, setStartTime] = useState('');
  const [endDate, setEndDate] = useState('');
  const [endTime, setEndTime] = useState('');
  const [limited, setLimited] = useState(false);
  const [capacity, setCapacity] = useState('');
  const [place, setPlace] = useState<PlaceSelection | null>(null);
  const [savedPlace, setSavedPlace] = useState<string | null>(null);
  const [duplicates, setDuplicates] = useState<PlaceCandidate[] | null>(null);

  // Étape 4
  /*
   * F2.1 : le selecteur PARTAGE, qui porte l'export H.264 de la partie 5. Les deux
   * fonctions sont passees a `pickEventMedia`, pour qu'il n'existe qu'un seul
   * chemin de selection dans toute l'application.
   */
  const { pickFromLibrary, captureFromCamera } = useYeyamoMediaPicker();
  const [photos, setPhotos] = useState<EventPhoto[]>([]);
  /**
   * F2.1. La video choisie, ou `null`.
   *
   * <p>`progress` va de 0 a 1 et alimente la barre ; `cancel` interrompt l'envoi.
   * Les deux viennent de la partie 5, qui les avait livres pour la creation d'une
   * publication sans que cet ecran puisse en profiter.</p>
   */
  const [video, setVideo] = useState<{
    uri: string;
    mediaId: string | null;
    progress: number;
    cancel: () => void;
  } | null>(null);
  const [invalidMediaIds, setInvalidMediaIds] = useState<string[]>([]);

  const [sheetOpen, setSheetOpen] = useState(false);

  const draft = usePartnerEvent(eventId);
  const create = useCreatePartnerEvent();
  const update = useUpdatePartnerEvent(eventId);
  const publish = usePublishPartnerEvent(eventId);
  const ticketTypes = useTicketTypes(eventId);
  const addTicketType = useCreateTicketType(eventId);

  /** Un brouillon repris remplit le formulaire une seule fois. */
  const [loadedDraft, setLoadedDraft] = useState(false);
  useEffect(() => {
    const event = draft.data;
    if (!event || loadedDraft || !resumed) return;
    setTitle(event.title);
    setDescription(event.description ?? '');
    setStartDate(doualaDatePart(event.startAt));
    setStartTime(doualaTimePart(event.startAt));
    setEndDate(doualaDatePart(event.endAt));
    setEndTime(doualaTimePart(event.endAt));
    setLimited(event.capacity != null);
    setCapacity(event.capacity == null ? '' : String(event.capacity));
    setPhotos(event.mediaIds.map((mediaId) => ({ mediaId, uri: '', state: 'ready' as const })));
    setSavedPlace(event.placeId ?? event.locationName ?? null);
    if (event.placeId) {
      setPlace({
        kind: 'existing',
        place: {
          id: event.placeId,
          name: event.locationName ?? translate('partner.selectedPlace'),
          address: event.locationAddress,
          latitude: event.locationLatitude,
          longitude: event.locationLongitude,
        },
      });
    } else if (event.locationName) {
      setPlace({
        kind: 'proposed',
        name: event.locationName,
        address: event.locationAddress ?? '',
        city: '',
        point: event.locationLatitude != null && event.locationLongitude != null
          ? { latitude: event.locationLatitude, longitude: event.locationLongitude }
          : null,
      });
    }
    setLoadedDraft(true);
    /*
     * H2 1.3. Un brouillon dont la date est PASSEE s'ouvre sur ses dates.
     *
     * Ce qui arrivait sinon : le brouillon s'ouvrait directement a l'etape des
     * billets (3), donc l'etape « Date et lieu » n'etait jamais revue, et sa
     * validation -- qui refuse un debut passe (`datesValid`) -- ne s'appliquait
     * pas a la saisie reprise. L'organisateur allait jusqu'au bout, appuyait sur
     * « Publier », et le serveur refusait avec `EVENT_START_IN_PAST`
     * (`EventService:762`). Rien ne lui disait que c'etait la date, ni ou la
     * corriger : le brouillon restait DRAFT indefiniment.
     *
     * La date de fin n'est pas regardee : un evenement commence avant de finir,
     * donc un debut futur suffit a ce que l'etape soit franchissable.
     */
    const startsInThePast = new Date(event.startAt).getTime() <= Date.now();
    if (startsInThePast) {
      setFailure(translate('partner.thisDraftsStartDateIsInThe'));
      setStep(2);
      return;
    }
    // Un brouillon repris s'ouvre a l'etape des billets : les deux premieres sont
    // deja remplies, et c'est la que la creation s'arrete le plus souvent.
    setStep(3);
  }, [translate, draft.data, loadedDraft, resumed]);

  const startAt = doualaToIso(startDate, startTime);
  const endAt = doualaToIso(endDate, endTime);

  // La fin est proposee trois heures apres le debut, une seule fois.
  useEffect(() => {
    if (!startAt || endDate || endTime) return;
    const proposed = defaultEndFrom(startAt);
    setEndDate(doualaDatePart(proposed));
    setEndTime(doualaTimePart(proposed));
  }, [startAt, endDate, endTime]);

  const titleValid = title.trim().length >= PARTNER_EVENT_LIMITS.titleMin
    && title.trim().length <= PARTNER_EVENT_LIMITS.titleMax;
  const descriptionValid = description.length <= PARTNER_EVENT_LIMITS.descriptionMax;
  const datesValid = Boolean(startAt && endAt
    && new Date(startAt).getTime() > Date.now()
    && new Date(startAt).getTime() < new Date(endAt).getTime());
  const capacityValid = !limited || Number(capacity) >= 1;
  const placeValid = place?.kind === 'existing'
    || (place?.kind === 'proposed' && place.name.trim().length > 0 && place.address.trim().length > 0 && place.point !== null);
  /**
   * Les medias prets a envoyer au serveur (F2.1).
   *
   * <p>Une VIDEO prete l'emporte sur les photos : les deux ne coexistent pas, et
   * l'etat garantit deja qu'un seul des deux est renseigne. L'identifiant de la
   * video est seul dans la liste, donc il est aussi la couverture -- c'est lui
   * qui commande le cadre de la page, et le badge de lecture.</p>
   */
  const readyIds = useMemo(
    () => (video?.mediaId ? [video.mediaId] : readyMediaIds(photos)),
    [photos, video?.mediaId],
  );
  const stepValid = step === 1 ? titleValid && descriptionValid
    : step === 2 ? datesValid && capacityValid && placeValid
      : step === 3 ? (ticketTypes.data?.length ?? 0) > 0
        : step === 4 ? readyIds.length > 0
          // L'étape « Équipe » (5) n'exige rien : un événement peut se passer
          // d'équipe, et son organisateur contrôle lui-même les entrées.
          : true;

  const schedule = fees.data ?? DEFAULT_FEE_SCHEDULE;
  const saving = create.isPending || update.isPending;

  /** Ce qui part au serveur pour la création, et pour chaque enregistrement. */
  const basePayload = (): PartnerEventUpdateInput => ({
    title: title.trim(),
    description: description.trim() || undefined,
    startAt: startAt!,
    endAt: endAt!,
    capacity: limited ? Number(capacity) : null,
  });

  const placePayload = () => {
    if (!place) return {};
    if (place.kind === 'existing') return { placeId: place.place.id };
    return {
      proposedPlace: {
        name: place.name.trim(),
        address: place.address.trim(),
        city: place.city.trim() || undefined,
        latitude: place.point!.latitude,
        longitude: place.point!.longitude,
        categoryId: place.categoryId,
      },
    };
  };

  /** La signature du lieu enregistré : inutile de reproposer le même. */
  const placeSignature = () => place?.kind === 'existing'
    ? place.place.id
    : place?.kind === 'proposed'
      ? `${place.name.trim()}|${place.point?.latitude}|${place.point?.longitude}`
      : null;

  const report = (error: unknown) => {
    const normalized = normalizeApiError(error);
    setFailure(getUserMessage(normalized));
    // Un appel interne muet : rien n'a ete enregistre, et reessayer est la reponse.
    setRetryable(normalized.code === 'DEPENDENCY_UNAVAILABLE' || normalized.isNetworkError === true);
    if (normalized.code === 'EVENT_MEDIA_INVALID' && normalized.invalidMediaIds) {
      setInvalidMediaIds(normalized.invalidMediaIds);
      setStep(4);
    }
    if (normalized.code === 'EVENT_PLACE_INVALID' || normalized.code === 'EVENT_PLACE_REQUIRED'
      || normalized.code === 'EVENT_PLACE_CONFLICT'
      // H2 1.3 : la date se corrige a l'etape 2, comme le lieu. Sans cette
      // branche, le refus de publier n'ouvrait aucune etape et l'organisateur
      // n'avait nulle part ou aller.
      || normalized.code === 'EVENT_START_IN_PAST') {
      setStep(2);
    }
  };

  /** Enregistre le brouillon : création au premier passage, mise à jour ensuite. */
  const saveDraft = async (withPlace: boolean): Promise<string | null> => {
    setFailure(null);
    setRetryable(false);
    try {
      if (!eventId) {
        const payload: PartnerEventInput = {
          organizerType: 'PARTNER',
          ...basePayload(),
          countryCode: profile.data?.primaryCountryCode ?? undefined,
          mediaIds: [],
          ...placePayload(),
        };
        const created = await create.mutateAsync(payload);
        setEventId(created.id);
        setSavedPlace(placeSignature());
        return created.id;
      }
      const changedPlace = withPlace && placeSignature() !== savedPlace;
      await update.mutateAsync({
        ...basePayload(),
        ...(changedPlace ? placePayload() : {}),
        ...(step === 4 ? { mediaIds: readyIds } : {}),
      });
      if (changedPlace) setSavedPlace(placeSignature());
      return eventId;
    } catch (error) {
      report(error);
      return null;
    }
  };

  const leaveStepTwo = async () => {
    // Avant de quitter l'etape, un lieu propose est compare aux lieux publies
    // existants : rattacher vaut mieux que creer un doublon.
    if (place?.kind === 'proposed' && duplicates === null) {
      try {
        const nearby = await placeLookupApi.nearby(
          place.point!.latitude,
          place.point!.longitude,
          DUPLICATE_RADIUS_KM,
          5,
        );
        if (nearby.length > 0) {
          setDuplicates(nearby);
          return;
        }
        setDuplicates([]);
      } catch {
        // La verification des doublons est une aide, pas une barriere : si
        // place-service ne repond pas, le serveur fera lui-meme le rapprochement.
        setDuplicates([]);
      }
    }
    if (await saveDraft(true)) setStep(3);
  };

  const continueFrom = async () => {
    if (step === 1) {
      setStep(2);
      return;
    }
    if (step === 2) {
      await leaveStepTwo();
      return;
    }
    if (step === 4) {
      if (await saveDraft(false)) {
        setInvalidMediaIds([]);
        setStep(5);
      }
      return;
    }
    // H2 1.4 : l'étape « Équipe » n'enregistre rien. Les invitations sont parties
    // au fur et à mesure, sur l'identifiant de l'événement, et le brouillon est
    // déjà à jour depuis l'étape 4.

    setStep(step + 1);
  };

  const addType = async (input: TicketTypeInput) => {
    setFailure(null);
    try {
      await addTicketType.mutateAsync(input);
      setSheetOpen(false);
    } catch (error) {
      report(error);
    }
  };

  /**
   * F2.1. L'etape accepte desormais des PHOTOS OU UNE VIDEO.
   *
   * <p><strong>Le defaut ferme (preuve P7).</strong> `pickEventPhotos` figeait
   * `mediaTypes: ['images']` : aucune video ne pouvait etre choisie pour un
   * evenement de partenaire. Aucune ligne `VIDEO_METADATA_SCRUBBED` n'est jamais
   * apparue dans les journaux de media-service, pour cette raison exacte.</p>
   *
   * <p>La selection passe maintenant par `useYeyamoMediaPicker`, donc par l'export
   * H.264 de la partie 5 : sans lui, une video d'iPhone partirait en HEVC, que le
   * serveur refuse (`EVENT_VIDEO_CODEC_UNSUPPORTED`).</p>
   *
   * <p><strong>Exclusif, et c'est volontaire.</strong> Choisir une video remplace
   * la galerie ; choisir des photos efface la video. La page d'un evenement pose
   * son cadre sur le PREMIER media, et meler les deux obligerait a decider lequel
   * commande -- pour un gain nul.</p>
   */
  const attachMedia = async (source: PhotoSource, kind: EventMediaKind) => {
    let picked;
    try {
      picked = await pickEventMedia(
        { pickFromLibrary, captureFromCamera },
        source,
        kind,
        PARTNER_EVENT_LIMITS.mediaMax - (kind === 'video' ? 0 : photos.length),
      );
    } catch (error) {
      // Video trop longue ou trop lourde : le message dit quoi faire.
      Alert.alert(translate('partner.videoRejected'), getUserMessage(error));
      return;
    }
    if (!picked || picked.uris.length === 0) return;

    if (picked.kind === 'video') {
      await attachVideo(picked.uris[0]);
      return;
    }

    // Des photos remplacent une video deja choisie : les deux ne coexistent pas.
    setVideo(null);
    const added: EventPhoto[] = picked.uris.map((uri) => ({ mediaId: null, uri, state: 'uploading' }));
    setPhotos((current) => [...current, ...added]);
    for (const photo of added) {
      try {
        const mediaId = await uploadEventPhoto(photo.uri);
        setPhotos((current) => current.map((item) =>
          item.uri === photo.uri ? { ...item, mediaId, state: 'ready' } : item));
      } catch {
        setPhotos((current) => current.map((item) =>
          item.uri === photo.uri ? { ...item, state: 'failed' } : item));
      }
    }
  };

  /**
   * Envoie la video choisie, avec progression et annulation (partie 5).
   *
   * <p>Chaque code de refus du serveur est traduit par `getUserMessage`, qui lit la
   * table de `errors.ts` -- ou le message du serveur quand il est deja en francais,
   * ce qui est le cas des trois refus video.</p>
   */
  const attachVideo = async (uri: string) => {
    const controller = new AbortController();
    setVideo({ uri, mediaId: null, progress: 0, cancel: () => controller.abort() });
    // Les photos et la video ne coexistent pas.
    setPhotos([]);
    try {
      const mediaId = await uploadEventVideo(uri, {
        onProgress: (fraction) => setVideo((current) =>
          current && current.uri === uri ? { ...current, progress: fraction } : current),
        signal: controller.signal,
      });
      setVideo((current) => current && current.uri === uri
        ? { ...current, mediaId, progress: 1 } : current);
    } catch (error) {
      setVideo(null);
      if (!controller.signal.aborted) {
        Alert.alert(translate('partner.videoRejected'), getUserMessage(error));
      }
    }
  };

  const retryPhoto = async (index: number) => {
    const photo = photos[index];
    if (!photo?.uri) return;
    setInvalidMediaIds((ids) => ids.filter((id) => id !== photo.mediaId));
    setPhotos((current) => current.map((item, position) =>
      position === index ? { ...item, state: 'uploading', mediaId: null } : item));
    try {
      const mediaId = await uploadEventPhoto(photo.uri);
      setPhotos((current) => current.map((item, position) =>
        position === index ? { ...item, mediaId, state: 'ready' } : item));
    } catch {
      setPhotos((current) => current.map((item, position) =>
        position === index ? { ...item, state: 'failed' } : item));
    }
  };

  const publishEvent = async () => {
    setFailure(null);
    try {
      await publish.mutateAsync();
      router.replace(`/(partner-dashboard)/events/${eventId}?published=1`);
    } catch (error) {
      const normalized = normalizeApiError(error);
      if (normalized.code === 'EVENT_PUBLISH_REQUIREMENTS_MISSING') {
        const missing = normalized.missingRequirements ?? [];
        setFailure(missing.includes('TICKET_TYPE') && missing.includes('MEDIA')
          ? translate('partner.addAtLeastOneTicketTypeAnd')
          : missing.includes('MEDIA')
            ? translate('partner.addAtLeastOnePhotoBeforePublishing')
            : translate('partner.addAtLeastOneTicketTypeBefore'));
        setStep(missing.includes('TICKET_TYPE') ? 3 : 4);
        return;
      }
      report(error);
    }
  };

  /*
   * H2 3.x. Le bouton RETOUR d'Android pose la meme question que la fleche.
   *
   * Sans cela, le bouton du telephone quittait l'ecran sans un mot : a l'etape 1
   * la saisie etait perdue, et aux etapes suivantes on sortait du parcours sans
   * savoir que le brouillon etait enregistre. La fleche de l'ecran, elle,
   * demandait deja confirmation -- deux comportements pour un meme geste.
   */
  useDiscardGuard({
    hasUnsavedWork: Boolean(title.trim() || description.trim() || eventId),
    enabled: !saving && !publish.isPending,
    title: eventId ? translate('create.leaveWithoutFinishing') : translate('partner.discardThisDraft'),
    message: eventId
      ? translate('partner.draftSavedResumeItFromMyEvents')
      : translate('partner.yourChangesHaventBeenSavedAndWill'),
    onDiscard: () => router.replace(eventId ? '/(partner-dashboard)/events' : '/(partner-dashboard)/dashboard'),
  });

  const quit = () => {
    if (!eventId) {
      /*
       * H2 1.3. Avant l'enregistrement du brouillon, la saisie n'existe que dans
       * cet écran.
       *
       * Le brouillon n'est créé qu'en quittant l'étape 2 : à l'étape 1, un titre
       * et une description tapés disparaissaient sans un mot dès que la flèche de
       * retour était touchée — y compris par erreur. Les étapes suivantes, elles,
       * reviennent en arrière sans rien perdre (`setStep(step - 1)`), et le
       * brouillon est déjà enregistré.
       */
      if (title.trim() || description.trim()) {
        Alert.alert(
          translate('partner.discardThisDraft'),
          translate('partner.yourChangesHaventBeenSavedAndWill'),
          [
            { text: translate('partner.keepEditing'), style: 'cancel' },
            { text: translate('partner.discard'), style: 'destructive', onPress: () => router.back() },
          ],
        );
        return;
      }
      router.back();
      return;
    }
    Alert.alert(
      translate('create.leaveWithoutFinishing'),
      translate('partner.draftSavedResumeItFromMyEvents'),
      [
        { text: translate('partner.keepEditing'), style: 'cancel' },
        { text: translate('create.leave'), onPress: () => router.replace('/(partner-dashboard)/events') },
      ],
    );
  };

  const saveAndLeave = async () => {
    if (await saveDraft(false)) {
      router.replace('/(partner-dashboard)/events');
    }
  };

  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-2 pt-2">
        <TouchableOpacity
          onPress={() => (step > 1 ? setStep(step - 1) : quit())}
          accessibilityRole="button"
          accessibilityLabel={step > 1 ? translate('partner.previousStep') : translate('create.leave')}
          className="mr-3 h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
        >
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        <View className="flex-1">
          <Text className="text-lg font-extrabold" style={{ color: colors.text }}>{translate('partner.createAnEvent')}</Text>
          <Text className="text-xs" style={{ color: colors.textSecondary }}>{STEP_TITLES[step - 1]}</Text>
        </View>
        <TouchableOpacity onPress={quit} accessibilityRole="button" accessibilityLabel={translate('common.close')} className="h-11 w-11 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}>
          <Icon name="close" size={21} color={colors.text} />
        </TouchableOpacity>
      </View>

      <View className="px-4">
        <YeyamoFormProgress
          currentStep={step}
          totalSteps={TOTAL_STEPS}
          label={translate('partner.stepV0OfV1', { v0: String(step), v1: String(TOTAL_STEPS) })}
          description={STEP_TITLES[step - 1]}
        />
      </View>

      <KeyboardAvoidingView className="flex-1" behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ padding: 16, paddingBottom: 40 }}>
          {step === 1 ? (
            <View>
              <Input
                label={translate('partner.eventTitle')}
                value={title}
                onChangeText={(value) => setTitle(value.slice(0, PARTNER_EVENT_LIMITS.titleMax))}
                placeholder={translate('partner.eGRiversideConcert')}
                autoCapitalize="sentences"
                helperText={translate('partner.v0V1AtLeastV2Characters', { v0: String(title.trim().length), v1: String(PARTNER_EVENT_LIMITS.titleMax), v2: String(PARTNER_EVENT_LIMITS.titleMin) })}
              />
              <View className="h-4" />
              <Input
                label={translate('events.description')}
                value={description}
                onChangeText={(value) => setDescription(value.slice(0, PARTNER_EVENT_LIMITS.descriptionMax))}
                placeholder={translate('partner.programPerformersAtmosphere')}
                multiline
                autoCapitalize="sentences"
                helperText={`${description.length} / ${PARTNER_EVENT_LIMITS.descriptionMax}`}
              />
            </View>
          ) : null}

          {step === 2 ? (
            <View>
              <DateTimeField label={translate('adventure.startDate')} value={startDate} onChange={setStartDate} mode="date" required minimumDate={new Date()} />
              <DateTimeField label={translate('partner.startTime')} value={startTime} onChange={setStartTime} mode="time" required />
              <DateTimeField label={translate('adventure.endDate')} value={endDate} onChange={setEndDate} mode="date" required />
              <DateTimeField label={translate('partner.endTime')} value={endTime} onChange={setEndTime} mode="time" required />
              {startAt && !datesValid ? (
                <Text className="mb-3 text-xs" style={{ color: colors.danger }}>
                  {translate('partner.theEventMustStartInTheFuture')}
                </Text>
              ) : null}

              <View
                className="mb-4 flex-row items-center justify-between p-3.5"
                style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
              >
                <View className="flex-1 pr-3">
                  <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('partner.limitCapacity')}</Text>
                  <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>
                    {translate('partner.withoutALimitCapacityDependsOnTicket')}
                  </Text>
                </View>
                <Switch
                  value={limited}
                  onValueChange={setLimited}
                  trackColor={{ false: colors.border, true: '#FCA5A5' }}
                  thumbColor={limited ? colors.primary : '#FFFFFF'}
                />
              </View>
              {limited ? (
                <Input
                  label={translate('partner.totalCapacity')}
                  value={capacity}
                  onChangeText={(value) => setCapacity(value.replace(/[^0-9]/g, ''))}
                  keyboardType="number-pad"
                  placeholder="100"
                />
              ) : null}

              <View className="h-2" />
              <PlacePicker
                value={place}
                countryCode={profile.data?.primaryCountryCode}
                onChange={(next) => {
                  setPlace(next);
                  setDuplicates(null);
                }}
              />
              {duplicates && duplicates.length > 0 ? (
                <DuplicatePlacePanel
                  candidates={duplicates}
                  onPick={(candidate) => {
                    setPlace({ kind: 'existing', place: candidate });
                    setDuplicates([]);
                  }}
                  onReject={() => setDuplicates([])}
                />
              ) : null}
            </View>
          ) : null}

          {step === 3 ? (
            <View>
              <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('partner.ticketTypes')}</Text>
              <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
                {translate('partner.addAtLeastOneTypeATicket', { currency: 'FCFA' })}
              </Text>
              {ticketTypes.isPending ? <ActivityIndicator className="mt-5" color={colors.primary} /> : null}
              {(ticketTypes.data ?? []).map((type) => (
                <View
                  key={type.id}
                  className="mt-3 flex-row items-center p-3.5"
                  style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
                >
                  <View className="flex-1">
                    <Text className="text-sm font-bold" style={{ color: colors.text }}>{type.name}</Text>
                    <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>
                      {formatPrice(type.price)} · {type.quantityTotal} {translate('partner.tickets')}
                    </Text>
                  </View>
                  {!type.active ? (
                    <Text className="text-[11px] font-bold" style={{ color: colors.textMuted }}>{translate('partner.offSale')}</Text>
                  ) : null}
                </View>
              ))}
              <TouchableOpacity
                onPress={() => setSheetOpen(true)}
                accessibilityRole="button"
                className="mt-4 flex-row items-center justify-center gap-2"
                style={{ minHeight: 48, borderRadius: 12, borderWidth: 1, borderColor: colors.primary }}
              >
                <Icon library="feather" name="plus" size={17} color={colors.primary} />
                <Text className="text-sm font-bold" style={{ color: colors.primary }}>{translate('partner.addTicketType')}</Text>
              </TouchableOpacity>
            </View>
          ) : null}

          {step === 4 ? (
            <PhotosEditor
              photos={photos}
              invalidMediaIds={invalidMediaIds}
              onChange={setPhotos}
              onPick={(source) => void attachMedia(source, 'images')}
              onRetry={(index) => void retryPhoto(index)}
              /* F2.1 : photos OU vidéo. */
              onPickVideo={(source) => void attachMedia(source, 'video')}
              video={video}
              onRemoveVideo={() => setVideo(null)}
            />
          ) : null}

          {step === 5 ? (
            /*
             * Le MÊME composant que le tableau de bord de l'événement : ce que
             * l'organisateur utilise ici, il le retrouve ensuite à l'identique.
             * `eventId` est forcément présent — l'étape 2 a enregistré le
             * brouillon —, et le garde ci-dessous le redit pour que l'écran ne
             * tente jamais une invitation sans événement.
             */
            eventId ? (
              <EventTeamInvite eventId={eventId} />
            ) : (
              <Text className="text-sm" style={{ color: colors.textSecondary }}>
                {translate('partner.saveYourEventDetailsBeforeAddingTeam')}
              </Text>
            )
          ) : null}

          {step === 6 ? (
            <EventPreview
              title={title.trim()}
              description={description.trim()}
              startAt={startAt}
              endAt={endAt}
              placeName={place?.kind === 'existing' ? place.place.name : place?.kind === 'proposed' ? place.name : null}
              placeAddress={place?.kind === 'existing' ? place.place.address : place?.kind === 'proposed' ? place.address : null}
              pendingPlace={place?.kind === 'proposed'}
              coverMediaId={readyIds[0] ?? null}
              ticketTypes={ticketTypes.data ?? []}
            />
          ) : null}

          {failure ? (
            <View className="mt-5 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
              <Text className="text-sm" style={{ color: colors.danger }}>{failure}</Text>
              {retryable ? (
                <TouchableOpacity
                  onPress={() => void continueFrom()}
                  accessibilityRole="button"
                  className="mt-2 items-center justify-center"
                  style={{ minHeight: 44 }}
                >
                  {/* La saisie est conservee : rien n'a ete efface par l'echec. */}
                  <Text className="text-sm font-bold" style={{ color: colors.danger }}>{translate('common.retry')}</Text>
                </TouchableOpacity>
              ) : null}
            </View>
          ) : null}
        </ScrollView>

        <View className="border-t px-4 pb-4 pt-3" style={{ borderColor: colors.border }}>
          {step === TOTAL_STEPS ? (
            <Button label={translate('create.publish')} isLoading={publish.isPending} disabled={publish.isPending} onPress={() => void publishEvent()} />
          ) : (
            <Button
              label={translate('common.continue')}
              disabled={!stepValid || saving}
              isLoading={saving}
              onPress={() => void continueFrom()}
            />
          )}
          {step >= 3 ? (
            <TouchableOpacity
              onPress={() => void saveAndLeave()}
              accessibilityRole="button"
              className="mt-2 items-center justify-center"
              style={{ minHeight: 44 }}
            >
              <Text className="text-sm font-semibold" style={{ color: colors.textSecondary }}>
                {translate('partner.saveAsDraft')}
              </Text>
            </TouchableOpacity>
          ) : null}
        </View>
      </KeyboardAvoidingView>

      <TicketTypeSheet
        visible={sheetOpen}
        takenCodes={(ticketTypes.data ?? []).map((type) => type.code)}
        takenCategories={(ticketTypes.data ?? []).map((type) => type.category)}
        fees={schedule}
        isSubmitting={addTicketType.isPending}
        errorMessage={addTicketType.isError ? getUserMessage(addTicketType.error) : null}
        onSubmit={(input) => void addType(input)}
        onClose={() => setSheetOpen(false)}
      />
    </SafeScreen>
  );
}
