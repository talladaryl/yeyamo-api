import { useTypedT } from '@/features/language/useT';
import { memo, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { ActivityIndicator, Text, TouchableOpacity, View } from 'react-native';
import { Feather } from '@expo/vector-icons';
import { NativeMap, NativeMarker, PROVIDER_GOOGLE } from '@/components/maps/NativeMap';
import { Input } from '@/components/ui/Input';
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

export function AddressPicker({ label: labelProp, address, onChange }: AddressPickerProps) {
  const translate = useTypedT();
  const label = labelProp ?? translate('create.address');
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
  /** C7 3.5. Le nom saisi quand l'adresse inverse a échoué mais que la position est connue. */
  const [manualName, setManualName] = useState('');

  useEffect(() => {
    if (search.address) onChange(search.address);
    // onChange est appelé seulement quand le moteur a résolu une adresse.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [search.address]);

  // C7 3.5. Position connue sans adresse : le nom saisi tient lieu d'adresse, et
  // la sortie peut être publiée avec ces coordonnées. Un nom vide ne vaut rien :
  // l'écran refusera de continuer, comme pour une adresse absente.
  /*
   * H2 3.2. Le nom remonte au parent QUAND LA SAISIE S'ARRETE, pas a chaque
   * lettre.
   *
   * <p><strong>Le defaut.</strong> Cet effet dependait de `manualName`, donc il
   * partait a chaque frappe et appelait `onChange` avec un objet NEUF. Le parent
   * ecrivait alors son etat (`setAddress`) a chaque lettre, redessinait toute
   * l'etape -- carte comprise -- et le champ perdait le focus : le clavier
   * sautait a chaque caractere, et il fallait le rouvrir pour taper le
   * suivant.</p>
   *
   * <p>La valeur elle-meme n'a jamais ete perdue : elle vit dans `manualName`,
   * ici, et le champ reste pilote. Seule la REMONTEE est differee.</p>
   *
   * <p>`onEndEditing` et un repli au demontage : l'un couvre « Terminer » et la
   * sortie du champ, l'autre couvre l'utilisateur qui appuie directement sur
   * « Continuer » sans fermer le clavier.</p>
   */
  const pushManualName = useCallback(() => {
    const position = search.manualPosition;
    if (!position) return;
    const name = manualName.trim();
    onChange(name
      ? { placeId: null, formattedAddress: name, displayName: name,
          latitude: position.latitude, longitude: position.longitude }
      : null);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [manualName, search.manualPosition]);

  // Une position qui apparait, ou qui change, sans nom saisi : le parent doit
  // savoir qu'il n'a pas encore d'adresse utilisable.
  useEffect(() => {
    if (!search.manualPosition) return;
    if (manualName.trim()) return;
    onChange(null);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [search.manualPosition]);

  const latestPush = useRef(pushManualName);
  latestPush.current = pushManualName;
  useEffect(() => () => { latestPush.current(); }, []);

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
    setManualName('');
    onChange(null);
  };

  if (chosen) {
    return <View className="gap-3">
      <PositionPreview latitude={chosen.latitude} longitude={chosen.longitude} />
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
          accessibilityLabel={translate('location.changeAddress')}
          className="mt-3 self-start rounded-xl border px-4 py-2"
          style={{ borderColor: colors.border }}
        >
          <Text className="text-xs font-semibold" style={{ color: colors.text }}>{translate('location.change')}</Text>
        </TouchableOpacity>
      </View>
    </View>;
  }

  // C7 3.5. Le fournisseur de cartes a refusé, mais la position est là : plutôt
  // que de la perdre, on demande un nom de lieu. La sortie part alors avec ces
  // coordonnées et ce nom -- exactement ce qui manquait pour publier.
  if (search.manualPosition) {
    return <View className="gap-3">
      <PositionPreview latitude={search.manualPosition.latitude} longitude={search.manualPosition.longitude} />
      <View className="rounded-2xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.surface }}>
        <View className="flex-row items-start gap-3">
          <Feather name="map-pin" size={18} color={colors.primary} />
          <Text className="flex-1 text-xs leading-5" style={{ color: colors.textSecondary }}>
            {translate('location.yourLocationWasSavedButWeCouldnt')}
          </Text>
        </View>
        <View className="mt-3">
          <Input
            label={translate('create.placeName')}
            value={manualName}
            onChangeText={setManualName}
            placeholder={translate('location.eGParkEntranceDiderosJunction')}
            autoCapitalize="sentences"
            returnKeyType="done"
            onEndEditing={pushManualName}
            onBlur={pushManualName}
          />
        </View>
        <TouchableOpacity
          onPress={changeAddress}
          accessibilityRole="button"
          accessibilityLabel={translate('location.changeAddress')}
          className="mt-1 self-start rounded-xl border px-4 py-2"
          style={{ borderColor: colors.border }}
        >
          <Text className="text-xs font-semibold" style={{ color: colors.text }}>{translate('location.change')}</Text>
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
      placeholder={translate('location.streetNeighborhoodVenue')}
      helperText={translate('location.enterAtLeastV0Characters', { v0: String(MIN_ADDRESS_QUERY_LENGTH) })}
      isLoading={search.isSearching || search.isResolving}
      error={search.error ?? undefined}
      emptyMessage={translate('location.noAddressFound')}
      minQueryLength={MIN_ADDRESS_QUERY_LENGTH}
    />
    <TouchableOpacity
      onPress={() => { void takeCurrentPosition(); }}
      disabled={location.isLoading || search.isResolving}
      accessibilityRole="button"
      accessibilityLabel={translate('create.useMyCurrentLocation')}
      className="flex-row items-center gap-3 rounded-2xl border p-4"
      style={{ borderColor: colors.border, backgroundColor: colors.surface, opacity: location.isLoading ? 0.6 : 1 }}
    >
      {location.isLoading
        ? <ActivityIndicator color={colors.primary} />
        : <Feather name="crosshair" size={18} color={colors.primary} />}
      <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('location.myCurrentLocation')}</Text>
    </TouchableOpacity>
    {location.error ? <View className="gap-2">
      <Text className="text-xs leading-5" style={{ color: colors.textSecondary }}>{location.error}</Text>
      {location.settingsRequired ? <TouchableOpacity
        onPress={location.openSettings}
        accessibilityRole="button"
        accessibilityLabel={translate('create.openSettings')}
        className="self-start rounded-xl border px-4 py-2"
        style={{ borderColor: colors.border }}
      >
        <Text className="text-xs font-semibold" style={{ color: colors.text }}>{translate('create.openSettings')}</Text>
      </TouchableOpacity> : null}
    </View> : null}
  </View>;
}

/** L'aperçu d'une position : une carte figée, un marqueur, rien de cliquable. */
/**
 * L'apercu de la position (H2 3.2).
 *
 * <p>Memoise : une carte native est couteuse a redessiner, et c'est elle qui
 * reprenait le focus quand le parent se redessinait pendant la saisie. Ses deux
 * proprietes sont des nombres, donc la comparaison par defaut suffit -- elle ne
 * se redessine que si la position change vraiment.</p>
 */
const PositionPreview = memo(function PositionPreview({ latitude, longitude }: { latitude: number; longitude: number }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="h-48 overflow-hidden rounded-2xl border" style={{ borderColor: colors.border }}>
    <NativeMap
      provider={PROVIDER_GOOGLE}
      style={{ flex: 1 }}
      pointerEvents="none"
      scrollEnabled={false}
      zoomEnabled={false}
      rotateEnabled={false}
      pitchEnabled={false}
      region={{ latitude, longitude, latitudeDelta: 0.01, longitudeDelta: 0.01 }}
    >
      <NativeMarker coordinate={{ latitude, longitude }} pinColor={colors.primary} />
    </NativeMap>
  </View>;
});
