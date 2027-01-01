import { useTypedT } from '@/features/language/useT';
import { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Alert, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { AddressPicker } from '@/components/location/AddressPicker';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { Icon } from '@/components/ui/Icon';
import { Input } from '@/components/ui/Input';
import { Stepper } from '@/components/ui/Stepper';
import { FormSelect } from '@/components/ui/FormSelect';
import { usePartnerStore } from '@/features/partner/partner.store';
import { useAuthStore } from '@/features/auth/auth.store';
import { placesApi } from '@/features/places/places.api';
import { matchRegionAndCity, type ReferenceCity } from '@/features/places/place-location';
import { useThemeStore } from '@/features/theme/theme.store';
import type { ResolvedAddress } from '@/features/geo/geo.api';

/**
 * CP 5.2 — l'étape « Localisation » d'un lieu, en une seule saisie.
 *
 * <p>Constat de Daryl : les listes « Région » et « Ville » étaient vides, et
 * l'étape 1 demandait déjà une « Localisation générale » avant que celle-ci
 * redemande l'adresse exacte.</p>
 *
 * <p>Trois corrections. Le référentiel est amorcé côté serveur (migration
 * {@code V12} de place-service : les tables étaient simplement vides). La
 * « Localisation générale » de l'étape 1 a disparu — elle n'était d'ailleurs
 * jamais envoyée au serveur. Et l'adresse passe par l'{@code AddressPicker} de
 * C5/C7, qui porte déjà la recherche, « Ma position actuelle », l'aperçu
 * cartographique, l'adresse en texte dessous, et le repli « Nom du lieu » quand
 * le fournisseur de cartes ne répond pas.</p>
 *
 * <p>Région et Ville restent obligatoires, mais préremplies dès que l'adresse
 * permet de les déduire. Jamais devinées : hors de portée, les deux listes
 * restent à remplir à la main.</p>
 */

const DEMO_REGION_CITIES: Record<string, string[]> = { Centre: ['Yaoundé', 'Mbalmayo', 'Obala'], Littoral: ['Douala', 'Edéa', 'Nkongsamba'], Ouest: ['Bafoussam', 'Foumban', 'Dschang'], Sud: ['Kribi', 'Ebolowa', 'Sangmélima'], 'Sud-Ouest': ['Buea', 'Limbe', 'Kumba'], 'Nord-Ouest': ['Bamenda', 'Kumbo'], Est: ['Bertoua', 'Batouri'], Adamaoua: ['Ngaoundéré'], Nord: ['Garoua'], 'Extrême-Nord': ['Maroua'] }; // i18n-exempt: noms géographiques de démonstration
const DEMO_REGIONS = Object.keys(DEMO_REGION_CITIES).map((value) => ({ label: value, value }));

export default function AddPlaceStep2Screen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const sessionMode = useAuthStore((state) => state.sessionMode);
  const isDemo = sessionMode?.startsWith('demo-') ?? false;
  const { placeForm, setPlaceForm, setPlaceStep } = usePartnerStore();

  /** L'adresse retenue : libellé et position, restaurés si l'on revient. */
  const [address, setAddress] = useState<ResolvedAddress | null>(
    placeForm.coordinates && placeForm.exact_address
      ? {
          placeId: null,
          formattedAddress: placeForm.exact_address,
          displayName: placeForm.exact_address,
          latitude: placeForm.coordinates.latitude,
          longitude: placeForm.coordinates.longitude,
        }
      : null,
  );
  const [regionValue, setRegionValue] = useState(placeForm.regionId ? String(placeForm.regionId) : placeForm.region || '');
  const [cityValue, setCityValue] = useState(placeForm.cityId || placeForm.city || '');
  const [landmarks, setLandmarks] = useState(placeForm.landmarks || '');
  const [errors, setErrors] = useState<Record<string, string | undefined>>({});
  /** Vrai quand la région et la ville viennent de l'adresse, pas d'un choix. */
  const [prefilled, setPrefilled] = useState(false);

  const regions = useQuery({ queryKey: ['partner', 'place-form', isDemo ? 'demo' : 'backend', 'regions'], enabled: sessionMode === 'backend', queryFn: placesApi.regions, staleTime: 5 * 60_000 });
  // CP 5.2. Tout le référentiel, et non la seule région choisie : c'est
  // justement la région que le préremplissage cherche.
  const allCities = useQuery({ queryKey: ['partner', 'place-form', 'backend', 'cities', 'all'], enabled: sessionMode === 'backend', queryFn: placesApi.allCities, staleTime: 5 * 60_000 });

  const regionId = isDemo ? undefined : Number(regionValue);
  const hasRegionId = typeof regionId === 'number' && Number.isInteger(regionId) && regionId > 0;
  const regionOptions = isDemo ? DEMO_REGIONS : (regions.data ?? []).filter((region) => region.active).map((region) => ({ label: region.name, value: String(region.id) }));
  const cityOptions = isDemo
    ? (DEMO_REGION_CITIES[regionValue] ?? []).map((city) => ({ label: city, value: city }))
    : (allCities.data ?? []).filter((city) => city.active && city.regionId === regionId).map((city) => ({ label: city.name, value: city.id }));

  const reference = useMemo<ReferenceCity[]>(
    () => (allCities.data ?? [])
      .filter((city) => city.active)
      .map((city) => ({ id: city.id, name: city.name, regionId: city.regionId, latitude: city.latitude, longitude: city.longitude })),
    [allCities.data],
  );

  // CP 5.2. L'adresse choisie propose une région et une ville. Un choix déjà
  // fait à la main n'est pas écrasé : seule une case encore vide est remplie.
  useEffect(() => {
    if (isDemo || !address || reference.length === 0) return;
    if (regionValue && cityValue) return;
    const match = matchRegionAndCity(address, reference);
    if (!match) return;
    setRegionValue(String(match.regionId));
    setCityValue(match.cityId);
    setPrefilled(true);
  }, [address, reference, isDemo, regionValue, cityValue]);

  const continueForm = () => {
    const selectedRegion = regionOptions.find((option) => option.value === regionValue);
    const selectedCity = cityOptions.find((option) => option.value === cityValue);
    const next = {
      address: address ? undefined : translate('partner.chooseThePlaceAddress'),
      region: regionValue ? undefined : translate('partner.selectARegion'),
      city: cityValue ? undefined : translate('partner.selectACity'),
    };
    setErrors(next);
    const first = Object.values(next).find(Boolean);
    if (first) return Alert.alert(translate('partner.checkTheLocation'), first);
    if (!isDemo && (!selectedRegion || !selectedCity)) return Alert.alert(translate('partner.locationUnavailable'), translate('partner.chooseAnActiveRegionAndCityFrom'));
    setPlaceForm({
      // `exact_address` est le champ que le serveur reçoit : il prend le libellé
      // de l'adresse retenue, y compris le nom saisi quand la recherche a échoué.
      exact_address: (address?.formattedAddress || address?.displayName || '').trim(),
      region: selectedRegion?.label ?? regionValue,
      regionId: isDemo ? undefined : Number(regionValue),
      city: selectedCity?.label ?? cityValue,
      cityId: isDemo ? undefined : cityValue,
      landmarks: landmarks.trim(),
      coordinates: address ? { latitude: address.latitude, longitude: address.longitude } : undefined,
    });
    setPlaceStep(3);
    router.push('/(partner)/add-place-step3');
  };

  const referenceUnavailable = !isDemo && !regions.isLoading && regionOptions.length === 0;

  /*
   * T2-B 2.2. Le pied de formulaire partagé, au-dessus du clavier.
   *
   * <p>Cette étape n'avait AUCUN `KeyboardAvoidingView`, et son bouton vivait
   * dans une barre `absolute bottom-0` : le clavier le recouvrait, et le champ
   * actif — « Nom du lieu », juste après « Ma position » — restait sous lui.
   * `YeyamoFormScreen` rétrécit la zone de défilement, ce qui remonte
   * automatiquement le champ et garde le bouton visible.</p>
   */
  return <YeyamoFormScreen
    banner={<><View className="flex-row items-center border-b px-4 py-3" style={{ borderColor: colors.border }}>
      <TouchableOpacity onPress={() => router.back()} className="h-11 w-11 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}><Icon name="arrow-back" size={22} color={colors.text} /></TouchableOpacity>
      <View className="ml-3"><Text className="text-lg font-extrabold" style={{ color: colors.text }}>{translate('collections.addAPlace')}</Text><Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('support.privacySections.location.title')}</Text></View>
    </View></>}
    contentContainerStyle={{ padding: 20 }}
    footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={continueForm} disabled={!isDemo && (regions.isLoading || allCities.isLoading)} />}
  >
    <View>
      <Stepper currentStep={2} totalSteps={5} />
      <View className="mb-5">
        <AddressPicker label={translate('partner.placeAddress')} address={address} onChange={(value) => { setAddress(value); if (!value) setPrefilled(false); }} />
        {errors.address ? <Text className="mt-2 text-xs" style={{ color: colors.primary }}>{errors.address}</Text> : null}
      </View>
      {referenceUnavailable ? (
        <View className="mb-5 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
          <Text className="text-sm font-bold" style={{ color: colors.text }}>{translate('partner.locationDataUnavailable')}</Text>
          <Text className="mt-1 text-xs leading-5" style={{ color: colors.textSecondary }}>{translate('partner.cantLoadRegionsRightNowTryAgain')}</Text>
          <TouchableOpacity onPress={() => { void regions.refetch(); void allCities.refetch(); }} className="mt-2 self-start px-3 py-2" style={{ borderRadius: 12, backgroundColor: colors.primary }} accessibilityRole="button">
            <Text className="text-xs font-bold text-white">{translate('common.retry')}</Text>
          </TouchableOpacity>
        </View>
      ) : null}
      <View className="gap-4">
        <FormSelect label={translate('explore.advanced.region')} value={regionValue} options={regionOptions} onChange={(value) => { setRegionValue(value); setCityValue(''); setPrefilled(false); }} error={errors.region} placeholder={regions.isLoading && !isDemo ? translate('auth.partnerScreen.loadingShort') : translate('partner.selectARegion2')} required />
        <FormSelect label={translate('explore.preferences.city')} value={cityValue} options={cityOptions} onChange={(value) => { setCityValue(value); setPrefilled(false); }} placeholder={allCities.isLoading && !isDemo ? translate('auth.partnerScreen.loadingShort') : hasRegionId || isDemo ? translate('partner.selectACity2') : translate('partner.chooseARegionFirst')} error={errors.city} required />
        {prefilled ? (
          <Text className="-mt-2 text-xs" style={{ color: colors.textSecondary }}>
            {translate('partner.theRegionAndCityAreBasedOn')}
          </Text>
        ) : null}
        <Input label={translate('partner.landmark')} value={landmarks} onChangeText={setLandmarks} placeholder={translate('partner.eGNearThePharmacyAtThe')} multiline />
      </View>
    </View>
  </YeyamoFormScreen>;
}
