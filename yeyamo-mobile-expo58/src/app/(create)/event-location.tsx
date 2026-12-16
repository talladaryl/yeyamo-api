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
    ? { latitude: selectedPlacePoint?.latitude ?? null, longitude: selectedPlacePoint?.longitude ?? null, label: selectedPlaceLabel || 'Lieu de la sortie' }
    : { latitude: chosenAddress?.latitude ?? null, longitude: chosenAddress?.longitude ?? null, label: locationName.trim() || chosenAddress?.formattedAddress || 'Point de rendez-vous' });

  const continueToOrganisation = () => {
    if (mode === 'YEYAMO_PLACE' && !selectedPlaceId) {
      Alert.alert('Lieu requis', 'Recherchez puis choisissez un lieu Yeyamo, ou ajoutez un lieu personnalisé.');
      return;
    }
    if (mode === 'CUSTOM_LOCATION' && (!locationName.trim() || !chosenAddress)) {
      Alert.alert('Localisation incomplète', 'Indiquez le point de rendez-vous, puis cherchez son adresse ou utilisez votre position actuelle.');
      return;
    }
    if (!date || !time || !endTime) {
      Alert.alert('Horaire requis', 'Choisissez la date, l’heure de début et l’heure de fin.');
      return;
    }
    if (new Date(`${date}T${endTime}:00`) <= new Date(`${date}T${time}:00`)) {
      Alert.alert('Horaire invalide', 'L’heure de fin doit être postérieure à l’heure de début.');
      return;
    }

    setEventForm(mode === 'YEYAMO_PLACE'
      ? { location_mode: mode, location: selectedPlaceId, location_label: selectedPlaceLabel, location_address: selectedPlaceAddress, latitude: undefined, longitude: undefined, location_place_id: undefined, date, time, end_time: endTime }
      : { location_mode: mode, location: locationName.trim(), location_label: locationName.trim(), location_address: chosenAddress?.formattedAddress ?? '', latitude: String(chosenAddress?.latitude), longitude: String(chosenAddress?.longitude), location_place_id: chosenAddress?.placeId ?? undefined, date, time, end_time: endTime });
    router.push('/(create)/event-organization');
  };

  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={continueToOrganisation} />}>
    <YeyamoFormProgress currentStep={2} totalSteps={5} label="Créer une sortie" />
    <YeyamoFormStep title="Où et quand ?" description="Choisissez un lieu déjà présent sur Yeyamo ou ajoutez une localisation qui sera utilisée seulement pour cette sortie.">
      <View className="gap-5">
        <View className="flex-row gap-3">
          <LocationModeCard active={mode === 'YEYAMO_PLACE'} title="Lieu Yeyamo" description="Rechercher un lieu existant" onPress={() => setMode('YEYAMO_PLACE')} />
          <LocationModeCard active={mode === 'CUSTOM_LOCATION'} title="Lieu personnalisé" description="Pour cette sortie uniquement" onPress={() => setMode('CUSTOM_LOCATION')} />
        </View>

        {mode === 'YEYAMO_PLACE' ? <View className="gap-3">
          {selectedPlaceId ? <View className="rounded-2xl border p-4" style={{ borderColor: colors.primary, backgroundColor: colors.accentSoft }}>
            <Text className="text-sm font-bold" style={{ color: colors.text }}>{selectedPlaceLabel}</Text>
            {selectedPlaceAddress ? <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{selectedPlaceAddress}</Text> : null}
            <Button label="Changer de lieu" variant="ghost" size="sm" fullWidth={false} onPress={() => { setSelectedPlaceId(''); setSelectedPlaceLabel(''); setSelectedPlaceAddress(''); }} />
          </View> : <SearchSelect label="Rechercher un lieu" query={query} onQueryChange={setQuery} items={placeItems} onSelect={selectPlace} placeholder="Nom du parc, restaurant, musée…" helperText="Saisissez au moins deux caractères." isLoading={places.isFetching} error={places.isError ? 'La recherche de lieux est indisponible.' : undefined} emptyMessage="Aucun lieu trouvé. Vous pouvez ajouter un lieu personnalisé." />}
        </View> : <View className="gap-4">
          {/* C7 3.5. Renomme : quand l'adresse inverse echoue, le selecteur d'adresse
          demande lui aussi un « Nom du lieu ». Deux champs du meme nom sur un
          meme ecran ne se distinguent pas ; celui-ci designe le point de
          rencontre, l'autre l'adresse. La valeur envoyee ne change pas. */}
          <Input label="Point de rendez-vous *" value={locationName} onChangeText={setLocationName} placeholder="Ex. Entrée principale, Bonanjo" autoCapitalize="words" returnKeyType="next" />
          <AddressPicker label="Adresse *" address={chosenAddress} onChange={setChosenAddress} />
          <Text className="text-xs leading-5" style={{ color: colors.textSecondary }}>Cette localisation ne crée pas un lieu public Yeyamo. Pour proposer un lieu à la communauté, utilisez « Suggérer un lieu ».</Text>
        </View>}

        {draftRouteHref ? <TouchableOpacity onPress={() => router.push(draftRouteHref)} className="min-h-12 flex-row items-center justify-center rounded-xl border px-4 py-3" style={{ backgroundColor: colors.card, borderColor: colors.border }} activeOpacity={0.8} accessibilityRole="button" accessibilityLabel="Voir le trajet vers ce lieu"><Text className="text-sm font-extrabold" style={{ color: colors.text }}>Voir le trajet</Text></TouchableOpacity> : null}

        <View className="border-t pt-5" style={{ borderColor: colors.border }}>
          <Text className="mb-4 text-base font-bold" style={{ color: colors.text }}>Horaire de la sortie</Text>
          <DateTimeField label="Date" value={date} onChange={setDate} mode="date" required minimumDate={new Date()} />
          <View className="flex-row gap-3"><View className="flex-1"><DateTimeField label="Début" value={time} onChange={setTime} mode="time" required /></View><View className="flex-1"><DateTimeField label="Fin" value={endTime} onChange={setEndTime} mode="time" required /></View></View>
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
