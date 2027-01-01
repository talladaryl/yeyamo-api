import { useTypedT } from '@/features/language/useT';
import { useEffect, useMemo, useState } from 'react';
import { ActivityIndicator, Alert, KeyboardAvoidingView, Platform, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { DuplicatePlacePanel, PlacePicker, type PlaceSelection } from '@/components/partner-shared/PlacePicker';
import { PhotosEditor } from '@/components/partner-shared/PhotosEditor';
import { OfferRulesEditor, type OfferRules } from '@/components/partner-offers/OfferRulesEditor';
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
import { usePartnerOffer, useUpdateOffer } from '@/features/partner-offers/usePartnerOffers';
import { OFFER_LIMITS } from '@/features/partner-offers/partner-offers.types';
import { getUserMessage, normalizeApiError } from '@/services/api/errors';

export default function EditOfferScreen() {
  const translate = useTypedT();
  const params = useLocalSearchParams<{ id?: string }>();
  const offerId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const profile = usePartnerProfile();
  const fees = useTicketFees();
  const offer = usePartnerOffer(offerId);
  const update = useUpdateOffer(offerId);

  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [rules, setRules] = useState<OfferRules | null>(null);
  const [place, setPlace] = useState<PlaceSelection | null>(null);
  const [changingPlace, setChangingPlace] = useState(false);
  const [duplicates, setDuplicates] = useState<PlaceCandidate[] | null>(null);
  const [photos, setPhotos] = useState<EventPhoto[]>([]);
  const [invalidMediaIds, setInvalidMediaIds] = useState<string[]>([]);
  const [lockedFields, setLockedFields] = useState<string[]>([]);
  const [failure, setFailure] = useState<string | null>(null);
  const [retryable, setRetryable] = useState(false);
  const [loaded, setLoaded] = useState(false);

  useEffect(() => {
    const detail = offer.data;
    if (!detail || loaded) return;
    setTitle(detail.title);
    setDescription(detail.description ?? '');
    setRules({
      free: detail.unitPrice === 0,
      unitPrice: detail.unitPrice === 0 ? '' : String(detail.unitPrice),
      depositRate: detail.depositRate ?? OFFER_LIMITS.depositRateDefault,
      cancellationWindow: detail.cancellationWindow,
      lateToleranceMinutes: detail.lateToleranceMinutes ?? 30,
      maxPartySize: String(detail.maxPartySize),
    });
    setPhotos(detail.mediaIds.map((mediaId) => ({ mediaId, uri: '', state: 'ready' as const })));
    setLoaded(true);
  }, [offer.data, loaded]);

  const readyIds = useMemo(() => readyMediaIds(photos), [photos]);
  /** Dès la première réservation, le tarif, les règles et le lieu sont fermés. */
  const locked = offer.data?.hasConfirmedBookings ?? false;
  const titleValid = title.trim().length >= OFFER_LIMITS.titleMin
    && title.trim().length <= OFFER_LIMITS.titleMax;
  const price = Number((rules?.unitPrice ?? '').replace(/[^0-9]/g, ''));
  const priceValid = !rules || rules.free || price >= OFFER_LIMITS.minimumPaidPrice;
  const valid = titleValid && priceValid && readyIds.length > 0;

  const placePayload = () => {
    if (locked || !changingPlace || !place) return {};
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
    if (!rules || !offer.data) return;
    setFailure(null);
    setRetryable(false);
    setLockedFields([]);
    if (!locked && changingPlace && place?.kind === 'proposed' && place.point && duplicates === null) {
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
        mediaIds: readyIds,
        // Les champs verrouilles ne sont pas envoyes du tout : le serveur refuserait
        // la requete entiere, meme pour un changement de titre.
        ...(locked ? {} : {
          unitPrice: rules.free ? 0 : price,
          depositRate: offer.data.kind === 'TABLE' && !rules.free ? rules.depositRate : undefined,
          cancellationWindow: rules.cancellationWindow,
          lateToleranceMinutes: offer.data.kind === 'TABLE' ? rules.lateToleranceMinutes : undefined,
          maxPartySize: Number(rules.maxPartySize.replace(/[^0-9]/g, '')),
        }),
        ...placePayload(),
      });
      router.back();
    } catch (error) {
      const normalized = normalizeApiError(error);
      setFailure(getUserMessage(normalized));
      setRetryable(normalized.code === 'DEPENDENCY_UNAVAILABLE' || normalized.isNetworkError === true);
      if (normalized.code === 'OFFER_LOCKED_AFTER_BOOKINGS' && normalized.lockedFields) {
        setLockedFields(normalized.lockedFields);
      }
      if (normalized.code === 'OFFER_MEDIA_INVALID' && normalized.invalidMediaIds) {
        setInvalidMediaIds(normalized.invalidMediaIds);
      }
    }
  };

  const attachPhotos = async (source: PhotoSource) => {
    const uris = await pickEventPhotos(source, MEDIA_MAXIMUM - photos.length);
    if (!uris.length) return;
    const added: EventPhoto[] = uris.map((uri) => ({ mediaId: null, uri, state: 'uploading' }));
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

  if (offer.isPending || !rules) {
    return <SafeScreen><View className="flex-1 items-center justify-center"><ActivityIndicator color={colors.primary} /></View></SafeScreen>;
  }
  if (!offer.data) {
    return (
      <SafeScreen>
        <View className="flex-1 items-center justify-center px-8">
          <Text className="text-center text-sm" style={{ color: colors.textSecondary }}>{getUserMessage(offer.error)}</Text>
        </View>
      </SafeScreen>
    );
  }

  const detail = offer.data;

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
        <Text className="flex-1 text-lg font-extrabold" style={{ color: colors.text }}>{translate('partner.editOffer')}</Text>
      </View>

      <KeyboardAvoidingView className="flex-1" behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ padding: 16, paddingBottom: 40 }}>
          <Input
            label={translate('create.title2')}
            value={title}
            onChangeText={(value) => setTitle(value.slice(0, OFFER_LIMITS.titleMax))}
            helperText={`${title.trim().length} / ${OFFER_LIMITS.titleMax}`}
          />
          <View className="h-4" />
          <Input
            label={translate('events.description')}
            value={description}
            onChangeText={(value) => setDescription(value.slice(0, OFFER_LIMITS.descriptionMax))}
            multiline
            helperText={`${description.length} / ${OFFER_LIMITS.descriptionMax}`}
          />

          <View className="h-6" />
          <OfferRulesEditor
            kind={detail.kind}
            value={rules}
            fees={fees.data ?? DEFAULT_FEE_SCHEDULE}
            locked={locked}
            onChange={setRules}
          />
          {lockedFields.length > 0 ? (
            <View className="mt-3 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.dangerSoft }}>
              <Text className="text-xs" style={{ color: colors.danger }}>
                {translate('partner.fieldsRejectedByTheServer')} {lockedFields.join(', ')}.
              </Text>
            </View>
          ) : null}

          <View className="h-6" />
          {locked ? (
            <View className="p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated, borderWidth: 1, borderColor: colors.border }}>
              <View className="flex-row items-center">
                <Icon library="feather" name="lock" size={14} color={colors.textSecondary} />
                <Text className="ml-2 text-xs font-bold uppercase" style={{ color: colors.textSecondary }}>{translate('create.location')}</Text>
              </View>
              <Text className="mt-1 text-sm" style={{ color: colors.text }}>
                {detail.locationName ?? translate('booking.placeToBeConfirmed')}
              </Text>
              {detail.locationAddress ? (
                <Text className="text-xs" style={{ color: colors.textSecondary }}>{detail.locationAddress}</Text>
              ) : null}
              <Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>
                {translate('partner.youCantEditThisFieldAfterThe')}
              </Text>
            </View>
          ) : changingPlace ? (
            <>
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
              <Text className="mt-1 text-sm" style={{ color: colors.text }}>{detail.locationName ?? translate('booking.placeToBeConfirmed')}</Text>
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
            label={translate('partner.offerPhotos')}
            onChange={setPhotos}
            onPick={(source) => void attachPhotos(source)}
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
