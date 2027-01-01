import { useTypedT } from '@/features/language/useT';
import { useMemo, useRef, useState } from 'react';
import { Alert, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { AddressPicker } from '@/components/location/AddressPicker';
import { DateTimeField } from '@/components/ui/DateTimeField';
import { SearchSelect, type SearchSelectItem } from '@/components/ui/SearchSelect';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { useCreateStore } from '@/features/create/create.store';
import { usePlaces } from '@/features/places/usePlaces';
import type { ResolvedAddress } from '@/features/geo/geo.api';
import { useThemeStore } from '@/features/theme/theme.store';
import { routeScreenHref } from '@/features/maps/directions';

type LocationMode = 'YEYAMO_PLACE' | 'CUSTOM_LOCATION';

/** Reconstruit l'adresse deja choisie quand on revient sur cette etape. */
function asChosenAddress(form: { location_address?: string; latitude?: string; longitude?: string; location_place_id?: string }): ResolvedAddress | null {
  const latitude = Number(form.latitude);
  const longitude = Number(form.longitude);
  if (!form.location_address || !Number.isFinite(latitude) || !Number.isFinite(longitude)) return null;
  return {
    placeId: form.location_place_id ?? null,
    formattedAddress: form.location_address,
    displayName: form.location_address,
    latitude,
    longitude,
  };
}

export default function EventLocationScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const initial = useRef(useCreateStore.getState().eventForm).current;
  const setEventForm = useCreateStore((state) => state.setEventForm);
  const [mode, setMode] = useState<LocationMode>(initial.location_mode ?? 'YEYAMO_PLACE');
  const [query, setQuery] = useState('');
  const [selectedPlaceId, setSelectedPlaceId] = useState(initial.location_mode === 'YEYAMO_PLACE' ? initial.location ?? '' : '');
  const [selectedPlaceLabel, setSelectedPlaceLabel] = useState(initial.location_mode === 'YEYAMO_PLACE' ? initial.location_label ?? '' : '');
  const [selectedPlaceAddress, setSelectedPlaceAddress] = useState(initial.location_mode === 'YEYAMO_PLACE' ? initial.location_address ?? '' : '');
  // C6 R2. La position du lieu choisi, gardee a la selection : elle sert au
  // bouton « Voir le trajet », et uniquement a lui. Elle n'est pas envoyee avec
  // le formulaire -- un lieu Yeyamo porte deja ses coordonnees cote serveur.
  const [selectedPlacePoint, setSelectedPlacePoint] = useState<{ latitude: number; longitude: number } | null>(null);
  const [locationName, setLocationName] = useState(initial.location_mode === 'CUSTOM_LOCATION' ? initial.location ?? '' : '');
  const [chosenAddress, setChosenAddress] = useState<ResolvedAddress | null>(
    initial.location_mode === 'CUSTOM_LOCATION' ? asChosenAddress(initial) : null,
  );
  const [date, setDate] = useState(initial.date ?? '');
  const [time, setTime] = useState(initial.time ?? '');
  const [endTime, setEndTime] = useState(initial.end_time ?? '');
  const places = usePlaces({ search: query.trim().length >= 2 ? query.trim() : undefined });
  const placeItems = useMemo<SearchSelectItem[]>(() => (places.data?.pages.flatMap((page) => page.data) ?? []).map((place) => ({
    id: String(place.id),
    label: place.name,
    description: [place.category, place.city, place.address].filter(Boolean).join(' · ') || undefined,
  })), [places.data]);

  const selectPlace = (item: SearchSelectItem) => {
    setSelectedPlaceId(item.id);
    setSelectedPlaceLabel(item.label);
    setSelectedPlaceAddress(item.description ?? '');
    const chosen = (places.data?.pages.flatMap((page) => page.data) ?? []).find((place) => String(place.id) === item.id);
    setSelectedPlacePoint(chosen && chosen.lat != null && chosen.lng != null
      ? { latitude: Number(chosen.lat), longitude: Number(chosen.lng) }
      : null);
    setQuery('');
  };

  /**
   * C6 R2. « Voir le trajet » depuis la creation : l'organisateur verifie la
   * distance AVANT de publier, pendant qu'il peut encore changer de lieu. Le
   * bouton n'apparait que si une position est connue -- aucun bouton mort.
   */
  const draftRouteHref = routeScreenHref(mode === 'YEYAMO_PLACE'
    ? { latitude: selectedPlacePoint?.latitude ?? null, longitude: selectedPlacePoint?.longitude ?? null, label: selectedPlaceLabel || translate('events.location') }
    : { latitude: chosenAddress?.latitude ?? null, longitude: chosenAddress?.longitude ?? null, label: locationName.trim() || chosenAddress?.formattedAddress || translate('create.meetingPoint') });

  const continueToOrganisation = () => {
    if (mode === 'YEYAMO_PLACE' && !selectedPlaceId) {
      Alert.alert(translate('create.placeRequired'), translate('create.findAndSelectAYeyamoPlaceOr'));
      return;
    }
    if (mode === 'CUSTOM_LOCATION' && (!locationName.trim() || !chosenAddress)) {
      Alert.alert(translate('create.incompleteLocation'), translate('create.enterTheMeetingPointThenFindIts'));
      return;
    }
    if (!date || !time || !endTime) {
      Alert.alert(translate('create.scheduleRequired'), translate('create.chooseADateStartTimeAndEnd'));
      return;
    }
    if (new Date(`${date}T${endTime}:00`) <= new Date(`${date}T${time}:00`)) {
      Alert.alert(translate('create.invalidSchedule'), translate('create.endTimeMustBeAfterStartTime'));
      return;
    }

    setEventForm(mode === 'YEYAMO_PLACE'
      ? { location_mode: mode, location: selectedPlaceId, location_label: selectedPlaceLabel, location_address: selectedPlaceAddress, latitude: undefined, longitude: undefined, location_place_id: undefined, date, time, end_time: endTime }
      : { location_mode: mode, location: locationName.trim(), location_label: locationName.trim(), location_address: chosenAddress?.formattedAddress ?? '', latitude: String(chosenAddress?.latitude), longitude: String(chosenAddress?.longitude), location_place_id: chosenAddress?.placeId ?? undefined, date, time, end_time: endTime });
    router.push('/(create)/event-organization');
  };

  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={continueToOrganisation} />}>
    <YeyamoFormProgress currentStep={2} totalSteps={5} label={translate('create.createAnOuting')} />
    <YeyamoFormStep title={translate('create.whereAndWhen')} description={translate('create.chooseAnExistingPlaceOnYeyamoOr')}>
      <View className="gap-5">
        <View className="flex-row gap-3">
          <LocationModeCard active={mode === 'YEYAMO_PLACE'} title={translate('create.yeyamoPlace')} description={translate('create.searchExistingPlaces')} onPress={() => setMode('YEYAMO_PLACE')} />
          <LocationModeCard active={mode === 'CUSTOM_LOCATION'} title={translate('create.customLocation')} description={translate('create.forThisOutingOnly')} onPress={() => setMode('CUSTOM_LOCATION')} />
        </View>

        {mode === 'YEYAMO_PLACE' ? <View className="gap-3">
          {selectedPlaceId ? <View className="rounded-2xl border p-4" style={{ borderColor: colors.primary, backgroundColor: colors.accentSoft }}>
            <Text className="text-sm font-bold" style={{ color: colors.text }}>{selectedPlaceLabel}</Text>
            {selectedPlaceAddress ? <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{selectedPlaceAddress}</Text> : null}
            <Button label={translate('create.changePlace')} variant="ghost" size="sm" fullWidth={false} onPress={() => { setSelectedPlaceId(''); setSelectedPlaceLabel(''); setSelectedPlaceAddress(''); }} />
          </View> : <SearchSelect label={translate('create.searchForAPlace')} query={query} onQueryChange={setQuery} items={placeItems} onSelect={selectPlace} placeholder={translate('create.parkRestaurantOrMuseumName')} helperText={translate('create.enterAtLeastTwoCharacters')} isLoading={places.isFetching} error={places.isError ? translate('create.placeSearchIsUnavailable') : undefined} emptyMessage={translate('create.noPlacesFoundYouCanAddA')} />}
        </View> : <View className="gap-4">
          {/* C7 3.5. Renomme : quand l'adresse inverse echoue, le selecteur d'adresse
          demande lui aussi un « Nom du lieu ». Deux champs du meme nom sur un
          meme ecran ne se distinguent pas ; celui-ci designe le point de
          rencontre, l'autre l'adresse. La valeur envoyee ne change pas. */}
          <Input label={translate('create.meetingPoint2')} value={locationName} onChangeText={setLocationName} placeholder={translate('create.eGMainEntranceBonanjo')} autoCapitalize="words" returnKeyType="next" />
          <AddressPicker label={translate('create.address')} address={chosenAddress} onChange={setChosenAddress} />
          <Text className="text-xs leading-5" style={{ color: colors.textSecondary }}>{translate('create.thisLocationWontBecomeAPublicYeyamo')}</Text>
        </View>}

        {draftRouteHref ? <TouchableOpacity onPress={() => router.push(draftRouteHref)} className="min-h-12 flex-row items-center justify-center rounded-xl border px-4 py-3" style={{ backgroundColor: colors.card, borderColor: colors.border }} activeOpacity={0.8} accessibilityRole="button" accessibilityLabel={translate('create.getDirectionsToThisPlace')}><Text className="text-sm font-extrabold" style={{ color: colors.text }}>{translate('explore.mapScreen.seeRoute')}</Text></TouchableOpacity> : null}

        <View className="border-t pt-5" style={{ borderColor: colors.border }}>
          <Text className="mb-4 text-base font-bold" style={{ color: colors.text }}>{translate('create.outingSchedule')}</Text>
          <DateTimeField label={translate('events.date')} value={date} onChange={setDate} mode="date" required minimumDate={new Date()} />
          <View className="flex-row gap-3"><View className="flex-1"><DateTimeField label={translate('adventure.start')} value={time} onChange={setTime} mode="time" required /></View><View className="flex-1"><DateTimeField label={translate('adventure.end')} value={endTime} onChange={setEndTime} mode="time" required /></View></View>
        </View>
      </View>
    </YeyamoFormStep>
  </YeyamoFormScreen>;
}

function LocationModeCard({ active, title, description, onPress }: { active: boolean; title: string; description: string; onPress: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return <TouchableOpacity onPress={onPress} accessibilityRole="radio" accessibilityState={{ selected: active }} className="flex-1 rounded-2xl border p-4" style={{ borderColor: active ? colors.primary : colors.border, backgroundColor: active ? colors.accentSoft : colors.surface }}>
    <Text className="text-sm font-bold" style={{ color: colors.text }}>{title}</Text><Text className="mt-1 text-xs leading-4" style={{ color: colors.textSecondary }}>{description}</Text>
  </TouchableOpacity>;
}
