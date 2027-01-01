import { useEffect, useState } from 'react';
import { ActivityIndicator, Text, TouchableOpacity, View } from 'react-native';
import { Input } from '@/components/ui/Input';
import { Icon } from '@/components/ui/Icon';
import { NativeMap, NativeMarker, PROVIDER_GOOGLE } from '@/components/maps/NativeMap';
import { useLocation } from '@/hooks/useLocation';
import { useThemeStore } from '@/features/theme/theme.store';
import {
  usePlaceCategories,
  useNearbyPlaces,
  usePlaceSearch,
  type PlaceCandidate,
} from '@/features/partner-shared/places-lookup';
import { PROPOSED_PLACE_LIMITS } from '@/features/partner-events/partner-events.types';
import { useTypedT, useAppLanguage } from '@/features/language/useT';
import { categoryLabel } from '@/features/places/place-cover';

/** Ce que l'étape « Date et lieu » retient du choix du partenaire. */
export type PlaceSelection =
  | { kind: 'existing'; place: PlaceCandidate }
  | {
    kind: 'proposed';
    name: string;
    address: string;
    city: string;
    categoryId?: string;
    /** Le point que le partenaire a **posé** : jamais une valeur par défaut. */
    point: { latitude: number; longitude: number } | null;
  };

/**
 * Cadrage initial de la carte, par pays.
 *
 * <p>Ce n'est qu'un cadrage : il n'est **jamais** envoyé au serveur. Les coordonnées
 * transmises sont celles du point que le partenaire pose lui-même, et « Continuer »
 * reste inactif tant qu'il ne l'a pas fait.</p>
 */
const INITIAL_FRAMING: Record<string, { latitude: number; longitude: number }> = {
  CM: { latitude: 4.0469, longitude: 9.6966 },
};
const DEFAULT_FRAMING = INITIAL_FRAMING.CM;

/**
 * La mention que le partenaire doit lire avant de proposer un lieu.
 *
 * <p>Le sujet varie — un événement, une activité, une table — mais la promesse est la
 * même : le lieu attend une vérification, le sujet non.</p>
 */


export function PlacePicker({
  value,
  countryCode,
  onChange,
  /** « Lieu de l'événement » par défaut ; « Lieu de l'offre » pour une offre. */
  label: labelProp,
  /** Sujet de la mention fixe : « Votre événement », « Votre offre »… */
  subject: subjectProp,
}: {
  value: PlaceSelection | null;
  countryCode?: string | null;
  onChange: (value: PlaceSelection | null) => void;
  label?: string;
  subject?: string;
}) {
  const translate = useTypedT();
  const label = labelProp ?? translate('partner.venue');
  const subject = subjectProp ?? translate('partner.yourEvent');
  const colors = useThemeStore((state) => state.colors);
  const { location, requestLocation, isLoading: locating, error: locationError } = useLocation();
  const [query, setQuery] = useState('');
  const kind = value?.kind ?? null;

  // La position sert aux lieux proches et au premier cadrage de la carte. Elle est
  // demandee une seule fois, a l'ouverture de l'etape.
  useEffect(() => {
    void requestLocation();
  }, [requestLocation]);

  const nearby = useNearbyPlaces(location ? { latitude: location.latitude, longitude: location.longitude } : null);
  const search = usePlaceSearch(query);
  const results = query.trim().length >= 2 ? search.data ?? [] : nearby.data ?? [];
  const searching = query.trim().length >= 2 ? search.isFetching : nearby.isFetching;

  return (
    <View>
      <Text className="mb-2 text-sm font-semibold" style={{ color: colors.text }}>{label}</Text>
      <View className="mb-4 flex-row gap-3">
        <Tile
          icon="map-pin"
          label={translate('partner.existingPlaceOnYeyamo')}
          selected={kind === 'existing'}
          onPress={() => onChange(null)}
        />
        <Tile
          icon="plus-circle"
          label={translate('partner.newPlace')}
          selected={kind === 'proposed'}
          onPress={() => onChange({ kind: 'proposed', name: '', address: '', city: '', point: null })}
        />
      </View>

      {kind !== 'proposed' ? (
        <View>
          {value?.kind === 'existing' ? (
            <View
              className="mb-3 flex-row items-center p-3.5"
              style={{ borderRadius: 12, borderWidth: 1, borderColor: colors.primary, backgroundColor: colors.card }}
            >
              <Icon library="feather" name="map-pin" size={18} color={colors.primary} />
              <View className="ml-3 flex-1">
                <Text className="text-sm font-bold" style={{ color: colors.text }}>{value.place.name}</Text>
                <Text className="text-xs" style={{ color: colors.textSecondary }} numberOfLines={1}>
                  {value.place.address ?? translate('partner.noAddressProvided')}
                </Text>
              </View>
              <TouchableOpacity
                onPress={() => onChange(null)}
                accessibilityRole="button"
                style={{ minHeight: 44, justifyContent: 'center', paddingHorizontal: 8 }}
              >
                <Text className="text-xs font-bold" style={{ color: colors.primary }}>{translate('location.change')}</Text>
              </TouchableOpacity>
            </View>
          ) : (
            <>
              <Input
                label={translate('create.searchForAPlace')}
                value={query}
                onChangeText={setQuery}
                placeholder={translate('partner.placeName')}
                autoCapitalize="words"
                helperText={location
                  ? translate('partner.nearbyPlacesAppearFirst')
                  : translate('partner.allowLocationAccessToSeeNearbyPlaces')}
              />
              {locating || searching ? <ActivityIndicator className="mt-3" color={colors.primary} /> : null}
              {!searching && results.length === 0 ? (
                <Text className="mt-3 text-xs" style={{ color: colors.textSecondary }}>
                  {query.trim().length >= 2
                    ? translate('partner.noPlacesFoundYouCanSuggestA')
                    : translate('partner.searchByPlaceName')}
                </Text>
              ) : null}
              {results.slice(0, 12).map((place) => (
                <TouchableOpacity
                  key={place.id}
                  onPress={() => onChange({ kind: 'existing', place })}
                  accessibilityRole="button"
                  className="mt-2 flex-row items-center p-3"
                  style={{ minHeight: 44, borderRadius: 12, borderWidth: 1, borderColor: colors.border, backgroundColor: colors.card }}
                >
                  <Icon library="feather" name="map-pin" size={16} color={colors.textSecondary} />
                  <View className="ml-3 flex-1">
                    <Text className="text-sm font-semibold" style={{ color: colors.text }} numberOfLines={1}>{place.name}</Text>
                    {place.address ? (
                      <Text className="text-xs" style={{ color: colors.textSecondary }} numberOfLines={1}>{place.address}</Text>
                    ) : null}
                  </View>
                </TouchableOpacity>
              ))}
            </>
          )}
        </View>
      ) : (
        <ProposedPlaceFields
          value={value as Extract<PlaceSelection, { kind: 'proposed' }>}
          framing={location ?? INITIAL_FRAMING[(countryCode ?? 'CM').toUpperCase()] ?? DEFAULT_FRAMING}
          hasDeviceLocation={Boolean(location)}
          locationError={locationError}
          subject={subject}
          onChange={onChange}
        />
      )}
    </View>
  );
}

function ProposedPlaceFields({
  value,
  framing,
  hasDeviceLocation,
  locationError,
  subject,
  onChange,
}: {
  value: Extract<PlaceSelection, { kind: 'proposed' }>;
  framing: { latitude: number; longitude: number };
  hasDeviceLocation: boolean;
  locationError: string | null;
  subject: string;
  onChange: (value: PlaceSelection) => void;
}) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const language = useAppLanguage();
  const categories = usePlaceCategories();
  const point = value.point;

  return (
    <View>
      <Input
        label={translate('partner.placeName')}
        value={value.name}
        onChangeText={(name) => onChange({ ...value, name: name.slice(0, PROPOSED_PLACE_LIMITS.nameMax) })}
        placeholder={translate('partner.eGBarDesSports')}
        autoCapitalize="words"
      />
      <View className="h-3" />
      <Input
        label={translate('create.address2')}
        value={value.address}
        onChangeText={(address) => onChange({ ...value, address: address.slice(0, PROPOSED_PLACE_LIMITS.addressMax) })}
        placeholder={translate('partner.neighborhoodStreetLandmark')}
        autoCapitalize="sentences"
      />
      <View className="h-3" />
      <Input
        label={translate('explore.preferences.city')}
        value={value.city}
        onChangeText={(city) => onChange({ ...value, city: city.slice(0, PROPOSED_PLACE_LIMITS.cityMax) })}
        placeholder="Douala"
        autoCapitalize="words"
      />

      {categories.data?.length ? (
        <View className="mt-4">
          <Text className="mb-2 text-sm font-semibold" style={{ color: colors.text }}>{translate('partner.placeTypeOptional')}</Text>
          <View className="flex-row flex-wrap gap-2">
            {categories.data.slice(0, 12).map((category) => {
              const selected = value.categoryId === String(category.id);
              return (
                <TouchableOpacity
                  key={category.id}
                  onPress={() => onChange({ ...value, categoryId: selected ? undefined : String(category.id) })}
                  accessibilityRole="radio"
                  accessibilityState={{ selected }}
                  className="px-3 py-2"
                  style={{
                    borderRadius: 12,
                    borderWidth: 1,
                    borderColor: selected ? colors.primary : colors.border,
                    backgroundColor: selected ? colors.accentSoft : colors.card,
                  }}
                >
                  <Text className="text-xs font-semibold" style={{ color: selected ? colors.primary : colors.text }}>
                    {categoryLabel(category, language)}
                  </Text>
                </TouchableOpacity>
              );
            })}
          </View>
        </View>
      ) : null}

      <Text className="mb-2 mt-4 text-sm font-semibold" style={{ color: colors.text }}>
        {translate('partner.exactLocation')}
      </Text>
      <View className="overflow-hidden" style={{ height: 220, borderRadius: 12, borderWidth: 1, borderColor: colors.border }}>
        <NativeMap
          provider={PROVIDER_GOOGLE}
          style={{ flex: 1 }}
          initialRegion={{
            latitude: framing.latitude,
            longitude: framing.longitude,
            latitudeDelta: 0.02,
            longitudeDelta: 0.02,
          }}
          onPress={(event) => onChange({ ...value, point: event.nativeEvent.coordinate })}
        >
          {point ? (
            <NativeMarker
              coordinate={point}
              draggable
              onDragEnd={(event) => onChange({ ...value, point: event.nativeEvent.coordinate })}
            />
          ) : null}
        </NativeMap>
      </View>
      <View className="mt-2 flex-row items-center gap-3">
        {hasDeviceLocation ? (
          <TouchableOpacity
            onPress={() => onChange({ ...value, point: framing })}
            accessibilityRole="button"
            className="flex-row items-center gap-2 px-3"
            style={{ minHeight: 44, borderRadius: 12, borderWidth: 1, borderColor: colors.border }}
          >
            <Icon library="feather" name="crosshair" size={15} color={colors.primary} />
            <Text className="text-xs font-semibold" style={{ color: colors.primary }}>{translate('create.useMyLocation')}</Text>
          </TouchableOpacity>
        ) : null}
        <Text className="flex-1 text-xs" style={{ color: point ? colors.textSecondary : colors.danger }}>
          {point
            ? translate('partner.pinPlacedAtV0V1', { v0: String(point.latitude.toFixed(5)), v1: String(point.longitude.toFixed(5)) })
            : translate('partner.tapTheMapToDropAPin')}
        </Text>
      </View>
      {!hasDeviceLocation && locationError ? (
        <Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>{locationError}</Text>
      ) : null}

      <View className="mt-4 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
        <Text className="text-xs" style={{ color: colors.text }}>{translate('partner.placeNotice', { subject })}</Text>
      </View>
    </View>
  );
}

/**
 * « Est-ce l'un de ces lieux ? »
 *
 * <p>Affiché avant de quitter l'étape, quand des lieux publiés existent à moins de
 * 200 m du point posé. Rattacher l'événement à un lieu connu vaut mieux qu'un
 * doublon à valider — mais le partenaire garde le dernier mot.</p>
 */
export function DuplicatePlacePanel({
  candidates,
  onPick,
  onReject,
}: {
  candidates: PlaceCandidate[];
  onPick: (place: PlaceCandidate) => void;
  onReject: () => void;
}) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="mt-4 p-4" style={{ borderRadius: 12, borderWidth: 1, borderColor: colors.primary, backgroundColor: colors.card }}>
      <Text className="text-sm font-bold" style={{ color: colors.text }}>{translate('partner.isItOneOfThesePlaces')}</Text>
      <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
        {translate('partner.thesePlacesAreWithin200MetersOf')}
      </Text>
      {candidates.map((place) => (
        <TouchableOpacity
          key={place.id}
          onPress={() => onPick(place)}
          accessibilityRole="button"
          className="mt-3 flex-row items-center p-3"
          style={{ minHeight: 44, borderRadius: 12, borderWidth: 1, borderColor: colors.border }}
        >
          <Icon library="feather" name="map-pin" size={16} color={colors.textSecondary} />
          <View className="ml-3 flex-1">
            <Text className="text-sm font-semibold" style={{ color: colors.text }} numberOfLines={1}>{place.name}</Text>
            {place.address ? (
              <Text className="text-xs" style={{ color: colors.textSecondary }} numberOfLines={1}>{place.address}</Text>
            ) : null}
          </View>
        </TouchableOpacity>
      ))}
      <TouchableOpacity
        onPress={onReject}
        accessibilityRole="button"
        className="mt-3 items-center justify-center"
        style={{ minHeight: 44 }}
      >
        <Text className="text-sm font-bold" style={{ color: colors.primary }}>{translate('partner.noThisIsANewPlace')}</Text>
      </TouchableOpacity>
    </View>
  );
}

function Tile({
  icon,
  label,
  selected,
  onPress,
}: {
  icon: string;
  label: string;
  selected: boolean;
  onPress: () => void;
}) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <TouchableOpacity
      onPress={onPress}
      accessibilityRole="radio"
      accessibilityState={{ selected }}
      className="flex-1 items-start p-3.5"
      style={{
        minHeight: 88,
        borderRadius: 12,
        borderWidth: 1,
        borderColor: selected ? colors.primary : colors.border,
        backgroundColor: selected ? colors.accentSoft : colors.card,
      }}
    >
      <Icon library="feather" name={icon} size={20} color={selected ? colors.primary : colors.textSecondary} />
      <Text className="mt-2 text-xs font-bold" style={{ color: selected ? colors.primary : colors.text }}>
        {label}
      </Text>
    </TouchableOpacity>
  );
}
