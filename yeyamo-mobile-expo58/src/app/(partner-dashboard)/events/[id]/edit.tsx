import { useTypedT } from '@/features/language/useT';
import { useEffect, useMemo, useState } from 'react';
import { ActivityIndicator, Alert, KeyboardAvoidingView, Platform, ScrollView, Switch, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { DateTimeField } from '@/components/ui/DateTimeField';
import { DuplicatePlacePanel, PlacePicker, type PlaceSelection } from '@/components/partner-shared/PlacePicker';
import { PhotosEditor } from '@/components/partner-shared/PhotosEditor';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import { usePartnerEvent, useUpdatePartnerEvent } from '@/features/partner-events/usePartnerEvents';
import { useTicketTypes } from '@/features/partner-events/useTicketTypes';
import { placeLookupApi, DUPLICATE_RADIUS_KM, type PlaceCandidate } from '@/features/partner-shared/places-lookup';
import {
  doualaDatePart,
  doualaTimePart,
  doualaToIso,
  formatDoualaDateTime,
} from '@/features/partner-shared/douala-time';
import { pickEventMedia, readyMediaIds, uploadEventPhoto, uploadEventVideo, type EventMediaKind, type EventPhoto, type PhotoSource } from '@/features/partner-shared/media-photos';
import { useYeyamoMediaPicker } from '@/components/media/useYeyamoMediaPicker';
import { PARTNER_EVENT_LIMITS } from '@/features/partner-events/partner-events.types';
import { getUserMessage, normalizeApiError } from '@/services/api/errors';

export default function EditPartnerEventScreen() {
  const translate = useTypedT();
  const params = useLocalSearchParams<{ id?: string }>();
  const eventId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const profile = usePartnerProfile();
  const event = usePartnerEvent(eventId);
  const types = useTicketTypes(eventId);
  const update = useUpdatePartnerEvent(eventId);

  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [startDate, setStartDate] = useState('');
  const [startTime, setStartTime] = useState('');
  const [endDate, setEndDate] = useState('');
  const [endTime, setEndTime] = useState('');
  const [limited, setLimited] = useState(false);
  const [capacity, setCapacity] = useState('');
  const [place, setPlace] = useState<PlaceSelection | null>(null);
  const [changingPlace, setChangingPlace] = useState(false);
  const [duplicates, setDuplicates] = useState<PlaceCandidate[] | null>(null);
  /* F2.1 : le selecteur partage, qui porte l'export H.264 de la partie 5. */
  const { pickFromLibrary, captureFromCamera } = useYeyamoMediaPicker();
  const [photos, setPhotos] = useState<EventPhoto[]>([]);
  /** F2.1. La video choisie, ou `null`. */
  const [video, setVideo] = useState<{
    uri: string;
    mediaId: string | null;
    progress: number;
    cancel: () => void;
  } | null>(null);
  const [invalidMediaIds, setInvalidMediaIds] = useState<string[]>([]);
  const [lockedFields, setLockedFields] = useState<string[]>([]);
  const [failure, setFailure] = useState<string | null>(null);
  const [retryable, setRetryable] = useState(false);
  const [loaded, setLoaded] = useState(false);

  useEffect(() => {
    const detail = event.data;
    if (!detail || loaded) return;
    setTitle(detail.title);
    setDescription(detail.description ?? '');
    setStartDate(doualaDatePart(detail.startAt));
    setStartTime(doualaTimePart(detail.startAt));
    setEndDate(doualaDatePart(detail.endAt));
    setEndTime(doualaTimePart(detail.endAt));
    setLimited(detail.capacity != null);
    setCapacity(detail.capacity == null ? '' : String(detail.capacity));
    setPhotos(detail.mediaIds.map((mediaId) => ({ mediaId, uri: '', state: 'ready' as const })));
    setLoaded(true);
  }, [event.data, loaded]);

  const sold = (types.data ?? []).reduce((total, type) => total + type.quantitySold, 0);
  const totalQuantities = (types.data ?? []).reduce((total, type) => total + type.quantityTotal, 0);
  /** Dès la première vente, la date et le lieu sont fermés : un acheteur a payé pour eux. */
  const locked = sold > 0;

  const startAt = doualaToIso(startDate, startTime);
  const endAt = doualaToIso(endDate, endTime);
  /* F2.1 : une video prete l'emporte ; les deux ne coexistent pas. */
  const readyIds = useMemo(
    () => (video?.mediaId ? [video.mediaId] : readyMediaIds(photos)),
    [photos, video?.mediaId],
  );
  const titleValid = title.trim().length >= PARTNER_EVENT_LIMITS.titleMin
    && title.trim().length <= PARTNER_EVENT_LIMITS.titleMax;
  const datesValid = locked || Boolean(startAt && endAt && new Date(startAt).getTime() < new Date(endAt).getTime());
  const capacityNumber = limited ? Number(capacity) : null;
  const capacityValid = !limited
    || (capacityNumber !== null && capacityNumber >= 1 && capacityNumber >= sold && capacityNumber >= totalQuantities);
  const valid = titleValid && datesValid && capacityValid && readyIds.length > 0;

  const placePayload = () => {
    if (!changingPlace || !place) return {};
    if (place.kind === 'existing') return { placeId: place.place.id };
    if (!place.point || !place.name.trim() || !place.address.trim()) return {};
    return {
      proposedPlace: {
        name: place.name.trim(),
        address: place.address.trim(),
        city: place.city.trim() || undefined,
        latitude: place.point.latitude,
        longitude: place.point.longitude,
        categoryId: place.categoryId,
      },
    };
  };

  const save = async () => {
    setFailure(null);
    setRetryable(false);
    setLockedFields([]);
    // Un lieu propose est d'abord compare aux lieux publies proches.
    if (changingPlace && place?.kind === 'proposed' && place.point && duplicates === null) {
      try {
        const nearby = await placeLookupApi.nearby(place.point.latitude, place.point.longitude, DUPLICATE_RADIUS_KM, 5);
        if (nearby.length > 0) {
          setDuplicates(nearby);
          return;
        }
        setDuplicates([]);
      } catch {
        setDuplicates([]);
      }
    }
    try {
      await update.mutateAsync({
        title: title.trim(),
        description: description.trim() || undefined,
        startAt: startAt ?? event.data!.startAt,
        endAt: endAt ?? event.data!.endAt,
        capacity: limited ? capacityNumber : null,
        mediaIds: readyIds,
        ...placePayload(),
      });
      router.back();
    } catch (error) {
      const normalized = normalizeApiError(error);
      setFailure(getUserMessage(normalized));
      setRetryable(normalized.code === 'DEPENDENCY_UNAVAILABLE' || normalized.isNetworkError === true);
      if (normalized.code === 'EVENT_LOCKED_AFTER_SALES' && normalized.lockedFields) {
        setLockedFields(normalized.lockedFields);
      }
      if (normalized.code === 'EVENT_MEDIA_INVALID' && normalized.invalidMediaIds) {
        setInvalidMediaIds(normalized.invalidMediaIds);
      }
    }
  };

  /**
   * F2.1. La MODIFICATION accepte elle aussi photos OU video.
   *
   * <p>Exactement la meme regle qu'a la creation, et pour la meme raison : une
   * etape qui n'accepterait la video qu'a la creation obligerait a supprimer et
   * recreer un evenement pour y mettre une video.</p>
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
      Alert.alert(translate('partner.videoRejected'), getUserMessage(error));
      return;
    }
    if (!picked || picked.uris.length === 0) return;

    if (picked.kind === 'video') {
      await attachVideo(picked.uris[0]);
      return;
    }

    setVideo(null);
    const added: EventPhoto[] = picked.uris.map((uri) => ({ mediaId: null, uri, state: 'uploading' }));
    setPhotos((current) => [...current, ...added]);
    for (const photo of added) {
      try {
        const mediaId = await uploadEventPhoto(photo.uri);
        setPhotos((current) => current.map((item) => (item.uri === photo.uri ? { ...item, mediaId, state: 'ready' } : item)));
      } catch {
        setPhotos((current) => current.map((item) => (item.uri === photo.uri ? { ...item, state: 'failed' } : item)));
      }
    }
  };

  /** Envoie la video choisie, avec progression et annulation (partie 5). */
  const attachVideo = async (uri: string) => {
    const controller = new AbortController();
    setVideo({ uri, mediaId: null, progress: 0, cancel: () => controller.abort() });
    setPhotos([]);
    try {
      const mediaId = await uploadEventVideo(uri, {
        onProgress: (fraction) => setVideo((current) =>
          current && current.uri === uri ? { ...current, progress: fraction } : current),
        signal: controller.signal,
      });
      setVideo((current) => current && current.uri === uri ? { ...current, mediaId, progress: 1 } : current);
    } catch (error) {
      setVideo(null);
      if (!controller.signal.aborted) {
        Alert.alert(translate('partner.videoRejected'), getUserMessage(error));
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
    setPhotos((current) => current.map((item, position) => (position === index ? { ...item, state: 'uploading', mediaId: null } : item)));
    try {
      const mediaId = await uploadEventPhoto(photo.uri);
      setPhotos((current) => current.map((item, position) => (position === index ? { ...item, mediaId, state: 'ready' } : item)));
    } catch {
      setPhotos((current) => current.map((item, position) => (position === index ? { ...item, state: 'failed' } : item)));
    }
  };

  if (event.isPending) {
    return <SafeScreen><View className="flex-1 items-center justify-center"><ActivityIndicator color={colors.primary} /></View></SafeScreen>;
  }
  if (!event.data) {
    return (
      <SafeScreen>
        <View className="flex-1 items-center justify-center px-8">
          <Text className="text-center text-sm" style={{ color: colors.textSecondary }}>{getUserMessage(event.error)}</Text>
        </View>
      </SafeScreen>
    );
  }

  const detail = event.data;

  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-3 pt-2">
        <TouchableOpacity
          onPress={() => router.back()}
          accessibilityRole="button"
          accessibilityLabel={translate('common.back')}
          className="mr-3 h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
        >
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        <Text className="flex-1 text-lg font-extrabold" style={{ color: colors.text }}>{translate('partner.editEvent')}</Text>
      </View>

      <KeyboardAvoidingView className="flex-1" behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ padding: 16, paddingBottom: 40 }}>
          <Input
            label={translate('partner.eventTitle')}
            value={title}
            onChangeText={(value) => setTitle(value.slice(0, PARTNER_EVENT_LIMITS.titleMax))}
            helperText={`${title.trim().length} / ${PARTNER_EVENT_LIMITS.titleMax}`}
            error={lockedFields.includes('title') ? translate('partner.theServerRejectedThisField') : undefined}
          />
          <View className="h-4" />
          <Input
            label={translate('events.description')}
            value={description}
            onChangeText={(value) => setDescription(value.slice(0, PARTNER_EVENT_LIMITS.descriptionMax))}
            multiline
            helperText={`${description.length} / ${PARTNER_EVENT_LIMITS.descriptionMax}`}
          />

          <View className="h-5" />
          {locked ? (
            <ReadOnlyBlock
              label={translate('partner.dateAndTime')}
              value={`${formatDoualaDateTime(detail.startAt)} → ${formatDoualaDateTime(detail.endAt)}`}
              highlighted={lockedFields.some((field) => field === 'startAt' || field === 'endAt')}
            />
          ) : (
            <>
              <DateTimeField label={translate('adventure.startDate')} value={startDate} onChange={setStartDate} mode="date" required />
              <DateTimeField label={translate('partner.startTime')} value={startTime} onChange={setStartTime} mode="time" required />
              <DateTimeField label={translate('adventure.endDate')} value={endDate} onChange={setEndDate} mode="date" required />
              <DateTimeField label={translate('partner.endTime')} value={endTime} onChange={setEndTime} mode="time" required />
            </>
          )}

          <View
            className="mb-4 flex-row items-center justify-between p-3.5"
            style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
          >
            <View className="flex-1 pr-3">
              <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('partner.limitCapacity')}</Text>
              {sold > 0 ? (
                <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>
                  {sold} {translate('partner.ticketsSoldYouCantSetCapacityBelow')}
                </Text>
              ) : null}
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
              error={!capacityValid
                ? translate('partner.capacityMustBeAtLeastV0Tickets', { v0: String(Math.max(1, sold, totalQuantities)) })
                : lockedFields.includes('capacity') ? translate('partner.theServerRejectedThisField') : undefined}
            />
          ) : null}

          <View className="h-3" />
          {locked ? (
            <ReadOnlyBlock
              label={translate('create.location')}
              value={`${detail.locationName ?? translate('booking.placeToBeConfirmed')}${detail.locationAddress ? ` · ${detail.locationAddress}` : ''}`}
              highlighted={lockedFields.some((field) => field.startsWith('location') || field === 'placeId' || field === 'proposedPlace')}
            />
          ) : changingPlace ? (
            <>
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
              <TouchableOpacity
                onPress={() => { setChangingPlace(false); setPlace(null); setDuplicates(null); }}
                accessibilityRole="button"
                className="mt-3 items-center justify-center"
                style={{ minHeight: 44 }}
              >
                <Text className="text-sm font-semibold" style={{ color: colors.textSecondary }}>{translate('partner.keepCurrentPlace')}</Text>
              </TouchableOpacity>
            </>
          ) : (
            <View className="p-3.5" style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}>
              <Text className="text-xs font-bold uppercase" style={{ color: colors.textSecondary }}>{translate('create.location')}</Text>
              <Text className="mt-1 text-sm" style={{ color: colors.text }}>
                {detail.locationName ?? translate('booking.placeToBeConfirmed')}
              </Text>
              {detail.locationAddress ? (
                <Text className="text-xs" style={{ color: colors.textSecondary }}>{detail.locationAddress}</Text>
              ) : null}
              <TouchableOpacity
                onPress={() => setChangingPlace(true)}
                accessibilityRole="button"
                className="mt-2 justify-center"
                style={{ minHeight: 44 }}
              >
                <Text className="text-sm font-bold" style={{ color: colors.primary }}>{translate('create.changePlace')}</Text>
              </TouchableOpacity>
            </View>
          )}

          <View className="h-6" />
          <PhotosEditor
            photos={photos}
            invalidMediaIds={invalidMediaIds}
            onChange={setPhotos}
            onPick={(source) => void attachMedia(source, 'images')}
            onPickVideo={(source) => void attachMedia(source, 'video')}
            video={video}
            onRemoveVideo={() => setVideo(null)}
            onRetry={(index) => void retryPhoto(index)}
          />

          {failure ? (
            <View className="mt-5 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
              <Text className="text-sm" style={{ color: colors.danger }}>{failure}</Text>
              {retryable ? (
                <TouchableOpacity onPress={() => void save()} accessibilityRole="button" className="mt-2 items-center justify-center" style={{ minHeight: 44 }}>
                  <Text className="text-sm font-bold" style={{ color: colors.danger }}>{translate('common.retry')}</Text>
                </TouchableOpacity>
              ) : null}
            </View>
          ) : null}
        </ScrollView>

        <View className="border-t px-4 pb-4 pt-3" style={{ borderColor: colors.border }}>
          <Button label={translate('common.save')} disabled={!valid || update.isPending} isLoading={update.isPending} onPress={() => void save()} />
        </View>
      </KeyboardAvoidingView>
    </SafeScreen>
  );
}

/**
 * Un champ fermé par la première vente : affiché, jamais modifiable.
 *
 * <p>Le cadenas et la phrase disent pourquoi : quelqu'un a payé pour cette date et
 * cette adresse. `highlighted` passe en couleur de danger les champs que le serveur
 * vient de refuser (`details.fields` d'un `EVENT_LOCKED_AFTER_SALES`).</p>
 */
function ReadOnlyBlock({ label, value, highlighted }: { label: string; value: string; highlighted: boolean }) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return (
    <View
      className="mb-4 p-3.5"
      style={{
        borderRadius: 12,
        backgroundColor: colors.elevated,
        borderWidth: 1,
        borderColor: highlighted ? colors.danger : colors.border,
      }}
    >
      <View className="flex-row items-center">
        <Icon library="feather" name="lock" size={14} color={highlighted ? colors.danger : colors.textSecondary} />
        <Text className="ml-2 text-xs font-bold uppercase" style={{ color: highlighted ? colors.danger : colors.textSecondary }}>
          {label}
        </Text>
      </View>
      <Text className="mt-1 text-sm" style={{ color: colors.text }}>{value}</Text>
      <Text className="mt-1 text-xs" style={{ color: highlighted ? colors.danger : colors.textMuted }}>
        {translate('partner.youCantEditThisFieldAfterThe2')}
      </Text>
    </View>
  );
}
