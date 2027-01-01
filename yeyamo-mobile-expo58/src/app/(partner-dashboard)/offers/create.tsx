import { useTypedT } from '@/features/language/useT';
import { useEffect, useMemo, useState } from 'react';
import { Alert, KeyboardAvoidingView, Platform, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { DuplicatePlacePanel, PlacePicker, type PlaceSelection } from '@/components/partner-shared/PlacePicker';
import { PhotosEditor } from '@/components/partner-shared/PhotosEditor';
import { OfferRulesEditor, type OfferRules } from '@/components/partner-offers/OfferRulesEditor';
import { SlotForm } from '@/components/partner-offers/SlotForm';
import { OfferPreview } from '@/components/partner-offers/OfferPreview';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import { useTicketFees } from '@/features/partner-events/useTicketTypes';
import { DEFAULT_FEE_SCHEDULE } from '@/features/partner-shared/fees';
import { placeLookupApi, DUPLICATE_RADIUS_KM, type PlaceCandidate } from '@/features/partner-shared/places-lookup';
import {
  pickEventPhotos,
  readyMediaIds,
  uploadEventPhoto,
  MEDIA_MAXIMUM,
  type EventPhoto,
  type PhotoSource,
} from '@/features/partner-shared/media-photos';
import {
  useCreateOffer,
  usePartnerOffer,
  usePublishOffer,
  useUpdateOffer,
} from '@/features/partner-offers/usePartnerOffers';
import { useCreateRecurrence, useCreateSlot, useOfferSlots } from '@/features/partner-offers/useSlots';
import {
  OFFER_LIMITS,
  defaultCancellationWindow,
  type CreateOfferInput,
  type OfferKind,
  type RecurrenceResult,
  type UpdateOfferInput,
} from '@/features/partner-offers/partner-offers.types';
import { getUserMessage, normalizeApiError } from '@/services/api/errors';
import { useDiscardGuard } from '@/features/navigation/use-discard-guard';

const TOTAL_STEPS = 6;
function getStepTitles(translate: ReturnType<typeof useTypedT>) {
  return [translate('partner.typeAndDetails'), translate('create.location'), translate('partner.pricingAndRules'), translate('partner.timeSlots'), translate('places.photos'), translate('partner.previewAndPublish')];
}

export default function CreateOfferScreen() {
  const translate = useTypedT();
  const STEP_TITLES = getStepTitles(translate);
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const profile = usePartnerProfile();
  const fees = useTicketFees();
  const resumed = useLocalSearchParams<{ offerId?: string }>().offerId ?? '';

  const [step, setStep] = useState(1);
  const [offerId, setOfferId] = useState(resumed);
  const [failure, setFailure] = useState<string | null>(null);
  const [retryable, setRetryable] = useState(false);

  // Étape 1
  const [kind, setKind] = useState<OfferKind>('ACTIVITY');
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');

  // Étape 2
  const [place, setPlace] = useState<PlaceSelection | null>(null);
  const [savedPlace, setSavedPlace] = useState<string | null>(null);
  const [duplicates, setDuplicates] = useState<PlaceCandidate[] | null>(null);

  // Étape 3
  const [rules, setRules] = useState<OfferRules>({
    free: false,
    unitPrice: '',
    depositRate: OFFER_LIMITS.depositRateDefault,
    cancellationWindow: defaultCancellationWindow('ACTIVITY'),
    lateToleranceMinutes: 30,
    maxPartySize: String(OFFER_LIMITS.partySizeDefault),
  });

  // Étape 5
  const [photos, setPhotos] = useState<EventPhoto[]>([]);
  const [invalidMediaIds, setInvalidMediaIds] = useState<string[]>([]);

  const draft = usePartnerOffer(offerId);
  const create = useCreateOffer();
  const update = useUpdateOffer(offerId);
  const publish = usePublishOffer(offerId);
  const slots = useOfferSlots(offerId);
  const addSlot = useCreateSlot(offerId);
  const addRecurrence = useCreateRecurrence(offerId);
  const [recurrenceResult, setRecurrenceResult] = useState<RecurrenceResult | null>(null);

  /** Changer de type remet le délai et la tolérance à leur défaut. */
  const changeKind = (next: OfferKind) => {
    setKind(next);
    setRules((current) => ({
      ...current,
      cancellationWindow: defaultCancellationWindow(next),
      lateToleranceMinutes: 30,
    }));
  };

  /** Un brouillon repris remplit le formulaire une seule fois. */
  const [loadedDraft, setLoadedDraft] = useState(false);
  useEffect(() => {
    const offer = draft.data;
    if (!offer || loadedDraft || !resumed) return;
    setKind(offer.kind);
    setTitle(offer.title);
    setDescription(offer.description ?? '');
    setRules({
      free: offer.unitPrice === 0,
      unitPrice: offer.unitPrice === 0 ? '' : String(offer.unitPrice),
      depositRate: offer.depositRate ?? OFFER_LIMITS.depositRateDefault,
      cancellationWindow: offer.cancellationWindow,
      lateToleranceMinutes: offer.lateToleranceMinutes ?? 30,
      maxPartySize: String(offer.maxPartySize),
    });
    setPhotos(offer.mediaIds.map((mediaId) => ({ mediaId, uri: '', state: 'ready' as const })));
    setSavedPlace(offer.placeId ?? offer.locationName ?? null);
    if (offer.placeId) {
      setPlace({
        kind: 'existing',
        place: {
          id: offer.placeId,
          name: offer.locationName ?? translate('partner.selectedPlace'),
          address: offer.locationAddress,
          latitude: offer.locationLatitude,
          longitude: offer.locationLongitude,
        },
      });
    } else if (offer.locationName) {
      setPlace({
        kind: 'proposed',
        name: offer.locationName,
        address: offer.locationAddress ?? '',
        city: '',
        point: offer.locationLatitude != null && offer.locationLongitude != null
          ? { latitude: offer.locationLatitude, longitude: offer.locationLongitude }
          : null,
      });
    }
    setLoadedDraft(true);
    // Un brouillon repris s'ouvre a l'etape des creneaux : c'est la que la
    // creation s'arrete le plus souvent.
    setStep(4);
  }, [translate, draft.data, loadedDraft, resumed]);

  const price = Number(rules.unitPrice.replace(/[^0-9]/g, ''));
  const titleValid = title.trim().length >= OFFER_LIMITS.titleMin
    && title.trim().length <= OFFER_LIMITS.titleMax;
  const priceValid = rules.free || price >= OFFER_LIMITS.minimumPaidPrice;
  const partySize = Number(rules.maxPartySize.replace(/[^0-9]/g, ''));
  const partyValid = partySize >= 1 && partySize <= OFFER_LIMITS.partySizeMax;
  const placeValid = place?.kind === 'existing'
    || (place?.kind === 'proposed' && place.name.trim().length > 0 && place.address.trim().length > 0
      && place.point !== null);
  const readyIds = useMemo(() => readyMediaIds(photos), [photos]);
  const hasSlot = (slots.data ?? []).some((slot) => slot.open && new Date(slot.startsAt).getTime() > Date.now());

  const stepValid = step === 1 ? titleValid && description.length <= OFFER_LIMITS.descriptionMax
    : step === 2 ? placeValid
      : step === 3 ? priceValid && partyValid
        : step === 4 ? hasSlot
          : step === 5 ? readyIds.length > 0
            : true;

  const schedule = fees.data ?? DEFAULT_FEE_SCHEDULE;
  const saving = create.isPending || update.isPending;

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

  const placeSignature = () => (place?.kind === 'existing'
    ? place.place.id
    : place?.kind === 'proposed'
      ? `${place.name.trim()}|${place.point?.latitude}|${place.point?.longitude}`
      : null);

  const report = (error: unknown) => {
    const normalized = normalizeApiError(error);
    setFailure(getUserMessage(normalized));
    // Un appel interne muet : rien n'a ete enregistre, et reessayer est la reponse.
    setRetryable(normalized.code === 'DEPENDENCY_UNAVAILABLE' || normalized.isNetworkError === true);
    if (normalized.code === 'OFFER_MEDIA_INVALID' && normalized.invalidMediaIds) {
      setInvalidMediaIds(normalized.invalidMediaIds);
      setStep(5);
    }
    if (normalized.code === 'OFFER_PLACE_INVALID' || normalized.code === 'OFFER_PLACE_REQUIRED'
      || normalized.code === 'OFFER_PLACE_CONFLICT') {
      setStep(2);
    }
  };

  /** Enregistre le brouillon : création au premier passage, mise à jour ensuite. */
  const saveDraft = async (withPlace: boolean): Promise<string | null> => {
    setFailure(null);
    setRetryable(false);
    try {
      const base = {
        title: title.trim(),
        description: description.trim() || undefined,
        unitPrice: rules.free ? 0 : price,
        depositRate: kind === 'TABLE' && !rules.free ? rules.depositRate : undefined,
        cancellationWindow: rules.cancellationWindow,
        lateToleranceMinutes: kind === 'TABLE' ? rules.lateToleranceMinutes : undefined,
        maxPartySize: partySize,
      };
      if (!offerId) {
        const payload: CreateOfferInput = {
          kind,
          ...base,
          mediaIds: [],
          countryCode: profile.data?.primaryCountryCode ?? undefined,
          ...placePayload(),
        };
        const created = await create.mutateAsync(payload);
        setOfferId(created.id);
        setSavedPlace(placeSignature());
        return created.id;
      }
      const changedPlace = withPlace && placeSignature() !== savedPlace;
      const payload: UpdateOfferInput = {
        ...base,
        ...(changedPlace ? placePayload() : {}),
        ...(step === 5 ? { mediaIds: readyIds } : {}),
      };
      await update.mutateAsync(payload);
      if (changedPlace) setSavedPlace(placeSignature());
      return offerId;
    } catch (error) {
      report(error);
      return null;
    }
  };

  const leaveStepTwo = async () => {
    // Avant de quitter l'etape, un lieu propose est compare aux lieux publies
    // proches : rattacher vaut mieux que creer un doublon.
    if (place?.kind === 'proposed' && duplicates === null) {
      try {
        const nearby = await placeLookupApi.nearby(
          place.point!.latitude, place.point!.longitude, DUPLICATE_RADIUS_KM, 5);
        if (nearby.length > 0) {
          setDuplicates(nearby);
          return;
        }
        setDuplicates([]);
      } catch {
        // La verification des doublons est une aide, pas une barriere : le serveur
        // fera lui-meme le rapprochement.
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
    if (step === 3) {
      if (await saveDraft(false)) setStep(4);
      return;
    }
    if (step === 5) {
      if (await saveDraft(false)) {
        setInvalidMediaIds([]);
        setStep(6);
      }
      return;
    }
    setStep(step + 1);
  };

  const attachPhotos = async (source: PhotoSource) => {
    const uris = await pickEventPhotos(source, MEDIA_MAXIMUM - photos.length);
    if (!uris.length) return;
    const added: EventPhoto[] = uris.map((uri) => ({ mediaId: null, uri, state: 'uploading' }));
    setPhotos((current) => [...current, ...added]);
    for (const photo of added) {
      try {
        const mediaId = await uploadEventPhoto(photo.uri);
        setPhotos((current) => current.map((item) => (item.uri === photo.uri
          ? { ...item, mediaId, state: 'ready' } : item)));
      } catch {
        setPhotos((current) => current.map((item) => (item.uri === photo.uri
          ? { ...item, state: 'failed' } : item)));
      }
    }
  };

  const retryPhoto = async (index: number) => {
    const photo = photos[index];
    if (!photo?.uri) {
      Alert.alert(translate('partner.replacePhoto'), translate('partner.removeThisPhotoAndAddAnotherOne'));
      return;
    }
    setInvalidMediaIds((ids) => ids.filter((id) => id !== photo.mediaId));
    setPhotos((current) => current.map((item, position) => (position === index
      ? { ...item, state: 'uploading', mediaId: null } : item)));
    try {
      const mediaId = await uploadEventPhoto(photo.uri);
      setPhotos((current) => current.map((item, position) => (position === index
        ? { ...item, mediaId, state: 'ready' } : item)));
    } catch {
      setPhotos((current) => current.map((item, position) => (position === index
        ? { ...item, state: 'failed' } : item)));
    }
  };

  const publishOffer = async () => {
    setFailure(null);
    try {
      await publish.mutateAsync();
      router.replace(`/(partner-dashboard)/offers/${offerId}?published=1`);
    } catch (error) {
      const normalized = normalizeApiError(error);
      if (normalized.code === 'OFFER_PUBLISH_REQUIREMENTS_MISSING') {
        const missing = normalized.missingRequirements ?? [];
        setFailure(missing.includes('MEDIA') && missing.includes('SLOT')
          ? translate('partner.addAtLeastOneTimeSlotAnd')
          : missing.includes('MEDIA')
            ? translate('partner.addAtLeastOnePhotoBeforePublishing')
            : translate('partner.addAtLeastOneUpcomingTimeSlot'));
        setStep(missing.includes('SLOT') ? 4 : 5);
        return;
      }
      report(error);
    }
  };

  /*
   * H2 3.x. Le bouton RETOUR d'Android demande la meme chose que la fleche.
   *
   * Le brouillon n'existe qu'a partir de l'etape 2 : avant, le titre et le type
   * saisis ne vivent que dans cet ecran, et le bouton du telephone les jetait
   * sans un mot.
   */
  useDiscardGuard({
    hasUnsavedWork: Boolean(title.trim() || offerId),
    enabled: !saving && !publish.isPending,
    title: offerId ? translate('create.leaveWithoutFinishing') : translate('partner.discardThisDraft'),
    message: offerId
      ? translate('partner.draftSavedResumeItFromMyActivities')
      : translate('partner.yourChangesHaventBeenSavedAndWill'),
    onDiscard: () => router.replace('/(partner-dashboard)/offers'),
  });

  const quit = () => {
    if (!offerId) {
      /*
       * H2 3.x. Avant l'enregistrement du brouillon, la saisie n'existe qu'ici :
       * la fleche de retour ne doit pas la jeter en silence, pas plus que le
       * bouton du telephone.
       */
      if (title.trim()) {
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
      translate('partner.draftSavedResumeItFromMyActivities'),
      [
        { text: translate('partner.keepEditing'), style: 'cancel' },
        { text: translate('create.leave'), onPress: () => router.replace('/(partner-dashboard)/offers') },
      ],
    );
  };

  const saveAndLeave = async () => {
    if (await saveDraft(false)) router.replace('/(partner-dashboard)/offers');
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
          <Text className="text-lg font-extrabold" style={{ color: colors.text }}>{translate('partner.createAnOffer')}</Text>
          <Text className="text-xs" style={{ color: colors.textSecondary }}>{STEP_TITLES[step - 1]}</Text>
        </View>
        <TouchableOpacity
          onPress={quit}
          accessibilityRole="button"
          accessibilityLabel={translate('common.close')}
          className="h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
        >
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
              <Text className="mb-2 text-sm font-semibold" style={{ color: colors.text }}>{translate('partner.offerType')}</Text>
              <View className="mb-5 flex-row gap-3">
                <KindTile
                  icon="map"
                  title={translate('auth.partnerScreen.activity')}
                  subtitle={translate('partner.tourWorkshopOuting')}
                  selected={kind === 'ACTIVITY'}
                  disabled={Boolean(offerId)}
                  onPress={() => changeKind('ACTIVITY')}
                />
                <KindTile
                  icon="coffee"
                  title={translate('offers.table')}
                  subtitle={translate('partner.restaurantBarHotel')}
                  selected={kind === 'TABLE'}
                  disabled={Boolean(offerId)}
                  onPress={() => changeKind('TABLE')}
                />
              </View>
              {offerId ? (
                <Text className="mb-4 text-xs" style={{ color: colors.textMuted }}>
                  {translate('partner.youCantChangeTheTypeAfterCreation')}
                </Text>
              ) : null}
              <Input
                label={translate('create.title2')}
                value={title}
                onChangeText={(value) => setTitle(value.slice(0, OFFER_LIMITS.titleMax))}
                placeholder={kind === 'TABLE' ? translate('partner.eGDinnerAtARestaurant') : translate('partner.eGMarketTour')}
                autoCapitalize="sentences"
                helperText={translate('partner.v0V1AtLeastV2Characters', { v0: String(title.trim().length), v1: String(OFFER_LIMITS.titleMax), v2: String(OFFER_LIMITS.titleMin) })}
              />
              <View className="h-4" />
              <Input
                label={translate('events.description')}
                value={description}
                onChangeText={(value) => setDescription(value.slice(0, OFFER_LIMITS.descriptionMax))}
                placeholder={translate('partner.describeWhatYourGuestsWillExperience')}
                multiline
                autoCapitalize="sentences"
                helperText={`${description.length} / ${OFFER_LIMITS.descriptionMax}`}
              />
            </View>
          ) : null}

          {step === 2 ? (
            <View>
              <PlacePicker
                value={place}
                countryCode={profile.data?.primaryCountryCode}
                label={translate('partner.offerLocation')}
                subject={translate('partner.yourOffer')}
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
            <OfferRulesEditor kind={kind} value={rules} fees={schedule} onChange={setRules} />
          ) : null}

          {step === 4 ? (
            <View>
              <Text className="mb-1 text-sm font-semibold" style={{ color: colors.text }}>{translate('partner.timeSlots')}</Text>
              <Text className="mb-4 text-xs" style={{ color: colors.textSecondary }}>
                {translate('partner.addAnUpcomingTimeSlotToPublish')}
                {(slots.data ?? []).length > 0
                  ? translate('partner.slotsExist', { count: (slots.data ?? []).length })
                  : ''}
              </Text>
              <SlotForm
                kind={kind}
                isSubmitting={addSlot.isPending || addRecurrence.isPending}
                errorMessage={addSlot.isError ? getUserMessage(addSlot.error)
                  : addRecurrence.isError ? getUserMessage(addRecurrence.error) : null}
                result={recurrenceResult}
                onCreateOne={(input) => void addSlot.mutateAsync(input).catch(() => undefined)}
                onCreateRecurrence={(input) => void addRecurrence.mutateAsync(input)
                  .then(setRecurrenceResult).catch(() => undefined)}
              />
            </View>
          ) : null}

          {step === 5 ? (
            <PhotosEditor
              photos={photos}
              invalidMediaIds={invalidMediaIds}
              label={translate('partner.offerPhotos')}
              onChange={setPhotos}
              onPick={(source) => void attachPhotos(source)}
              onRetry={(index) => void retryPhoto(index)}
            />
          ) : null}

          {step === 6 ? (
            <OfferPreview
              kind={kind}
              title={title.trim()}
              description={description.trim()}
              unitPrice={rules.free ? 0 : price}
              depositRate={kind === 'TABLE' && !rules.free ? rules.depositRate : null}
              cancellationWindow={rules.cancellationWindow}
              lateToleranceMinutes={kind === 'TABLE' ? rules.lateToleranceMinutes : null}
              placeName={place?.kind === 'existing' ? place.place.name : place?.kind === 'proposed' ? place.name : null}
              placeAddress={place?.kind === 'existing' ? place.place.address : place?.kind === 'proposed' ? place.address : null}
              pendingPlace={place?.kind === 'proposed'}
              coverMediaId={readyIds[0] ?? null}
              slots={slots.data ?? []}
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
            <Button
              label={translate('create.publish')}
              isLoading={publish.isPending}
              disabled={publish.isPending}
              onPress={() => void publishOffer()}
            />
          ) : (
            <Button
              label={translate('common.continue')}
              disabled={!stepValid || saving}
              isLoading={saving}
              onPress={() => void continueFrom()}
            />
          )}
          {step >= 3 && offerId ? (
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
    </SafeScreen>
  );
}

function KindTile({
  icon,
  title,
  subtitle,
  selected,
  disabled,
  onPress,
}: {
  icon: string;
  title: string;
  subtitle: string;
  selected: boolean;
  disabled: boolean;
  onPress: () => void;
}) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <TouchableOpacity
      onPress={onPress}
      disabled={disabled}
      accessibilityRole="radio"
      accessibilityState={{ selected, disabled }}
      className="flex-1 items-start p-3.5"
      style={{
        minHeight: 96,
        borderRadius: 12,
        borderWidth: 1,
        borderColor: selected ? colors.primary : colors.border,
        backgroundColor: selected ? colors.accentSoft : colors.card,
        opacity: disabled && !selected ? 0.5 : 1,
      }}
    >
      <Icon library="feather" name={icon} size={20} color={selected ? colors.primary : colors.textSecondary} />
      <Text className="mt-2 text-sm font-bold" style={{ color: selected ? colors.primary : colors.text }}>
        {title}
      </Text>
      <Text className="mt-0.5 text-[11px]" style={{ color: colors.textSecondary }}>{subtitle}</Text>
    </TouchableOpacity>
  );
}
