import { useEffect, useMemo } from 'react';
import { ActivityIndicator, Text, TouchableOpacity, View } from 'react-native';
import { Feather } from '@expo/vector-icons';
import { NativeMap, NativeMarker, PROVIDER_GOOGLE } from '@/components/maps/NativeMap';
import { SearchSelect, type SearchSelectItem } from '@/components/ui/SearchSelect';
import { MIN_ADDRESS_QUERY_LENGTH, type ResolvedAddress } from '@/features/geo/geo.api';
import { useAddressSearch } from '@/features/geo/useAddressSearch';
import { useThemeStore } from '@/features/theme/theme.store';
import { useLocation } from '@/hooks/useLocation';

/**
 * Choisir une adresse (C5 K3).
 *
 * <p>Remplace le « touchez la carte pour positionner le lieu » : on cherche
 * l'adresse, ou on prend sa position actuelle. La carte n'est plus un outil de
 * saisie mais un aperçu de ce qui a été choisi, avec l'adresse en texte et un
 * bouton pour changer.</p>
 */

export interface AddressPickerProps {
  label?: string;
  address: ResolvedAddress | null;
  onChange: (address: ResolvedAddress | null) => void;
}

export function AddressPicker({ label = 'Adresse *', address, onChange }: AddressPickerProps) {
  const colors = useThemeStore((state) => state.colors);
  const location = useLocation();
  const biasedPosition = useMemo(
    () => () => (location.location
      ? { latitude: location.location.latitude, longitude: location.location.longitude }
      : null),
    [location.location],
  );
  const search = useAddressSearch({ position: biasedPosition });
  const chosen = search.address ?? address;

  useEffect(() => {
    if (search.address) onChange(search.address);
    // onChange est appelé seulement quand le moteur a résolu une adresse.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [search.address]);

  const items = useMemo<SearchSelectItem[]>(
    () => search.suggestions.map((suggestion) => ({
      id: suggestion.placeId,
      label: suggestion.mainText || suggestion.description,
      description: suggestion.secondaryText || null,
    })),
    [search.suggestions],
  );

  const takeCurrentPosition = async () => {
    const current = await location.requestLocation();
    if (!current) return; // le refus est déjà expliqué par le hook
    await search.useCurrentPosition({ latitude: current.latitude, longitude: current.longitude });
  };

  const changeAddress = () => {
    search.clear();
    onChange(null);
  };

  if (chosen) {
    return <View className="gap-3">
      <View className="h-48 overflow-hidden rounded-2xl border" style={{ borderColor: colors.border }}>
        <NativeMap
          provider={PROVIDER_GOOGLE}
          style={{ flex: 1 }}
          pointerEvents="none"
          scrollEnabled={false}
          zoomEnabled={false}
          rotateEnabled={false}
          pitchEnabled={false}
          region={{
            latitude: chosen.latitude,
            longitude: chosen.longitude,
            latitudeDelta: 0.01,
            longitudeDelta: 0.01,
          }}
        >
          <NativeMarker
            coordinate={{ latitude: chosen.latitude, longitude: chosen.longitude }}
            pinColor={colors.primary}
          />
        </NativeMap>
      </View>
      <View className="rounded-2xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.surface }}>
        <View className="flex-row items-start gap-3">
          <Feather name="map-pin" size={18} color={colors.primary} />
          <View className="flex-1">
            <Text className="text-sm font-bold" style={{ color: colors.text }}>{chosen.displayName}</Text>
            {chosen.formattedAddress && chosen.formattedAddress !== chosen.displayName
              ? <Text className="mt-1 text-xs leading-5" style={{ color: colors.textSecondary }}>{chosen.formattedAddress}</Text>
              : null}
          </View>
        </View>
        <TouchableOpacity
          onPress={changeAddress}
          accessibilityRole="button"
          accessibilityLabel="Changer l'adresse"
          className="mt-3 self-start rounded-xl border px-4 py-2"
          style={{ borderColor: colors.border }}
        >
          <Text className="text-xs font-semibold" style={{ color: colors.text }}>Changer</Text>
        </TouchableOpacity>
      </View>
    </View>;
  }

  return <View className="gap-3">
    <SearchSelect
      label={label}
      query={search.input}
      onQueryChange={search.setInput}
      items={items}
      onSelect={(item) => {
        const suggestion = search.suggestions.find((entry) => entry.placeId === item.id);
        if (suggestion) void search.select(suggestion);
      }}
      placeholder="Rue, quartier, établissement…"
      helperText={`Saisissez au moins ${MIN_ADDRESS_QUERY_LENGTH} caractères.`}
      isLoading={search.isSearching || search.isResolving}
      error={search.error ?? undefined}
      emptyMessage="Aucune adresse trouvée."
      minQueryLength={MIN_ADDRESS_QUERY_LENGTH}
    />
    <TouchableOpacity
      onPress={() => { void takeCurrentPosition(); }}
      disabled={location.isLoading || search.isResolving}
      accessibilityRole="button"
      accessibilityLabel="Utiliser ma position actuelle"
      className="flex-row items-center gap-3 rounded-2xl border p-4"
      style={{ borderColor: colors.border, backgroundColor: colors.surface, opacity: location.isLoading ? 0.6 : 1 }}
    >
      {location.isLoading
        ? <ActivityIndicator color={colors.primary} />
        : <Feather name="crosshair" size={18} color={colors.primary} />}
      <Text className="text-sm font-semibold" style={{ color: colors.text }}>Ma position actuelle</Text>
    </TouchableOpacity>
    {location.error ? <View className="gap-2">
      <Text className="text-xs leading-5" style={{ color: colors.textSecondary }}>{location.error}</Text>
      {location.settingsRequired ? <TouchableOpacity
        onPress={location.openSettings}
        accessibilityRole="button"
        accessibilityLabel="Ouvrir les réglages"
        className="self-start rounded-xl border px-4 py-2"
        style={{ borderColor: colors.border }}
      >
        <Text className="text-xs font-semibold" style={{ color: colors.text }}>Ouvrir les réglages</Text>
      </TouchableOpacity> : null}
    </View> : null}
  </View>;
}
