import { useRef, useState } from 'react';
import { Alert, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { NativeMap, NativeMarker, PROVIDER_GOOGLE } from '@/components/maps/NativeMap';
import { Input } from '@/components/ui/Input';
import { AdministrativeAreaFields, type AdministrativeAreaSelection } from '@/features/country/components/AdministrativeAreaFields';
import { useCountryStore } from '@/features/country/country.store';
import { useCreateStore } from '@/features/create/create.store';
import { useThemeStore } from '@/features/theme/theme.store';

type Coordinates = { latitude: number; longitude: number };
const neutralMapRegion = { latitude: 0, longitude: 0, latitudeDelta: 80, longitudeDelta: 80 };

export default function SuggestPlaceStep2Screen() {
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const initial = useRef(useCreateStore.getState().placeForm).current;
  const setPlaceForm = useCreateStore((state) => state.setPlaceForm);
  const setPlaceStep = useCreateStore((state) => state.setPlaceStep);
  const countryCode = useCountryStore((state) => state.selectedCountryCode);
  /*
   * F4 b. L'enchainement administratif vient du COMPOSANT PARTAGE.
   *
   * <p>Region, arrondissement, ville, localite : la cascade, les requetes et les
   * libelles vivent dans `AdministrativeAreaFields`, pour que cet ecran, le
   * profil et les filtres l'appliquent a l'identique. Cet ecran ne garde que ce
   * qu'il envoie au serveur.</p>
   */
  const [area, setArea] = useState<AdministrativeAreaSelection>({
    administrativeAreaId: initial.administrative_area_id,
    regionName: initial.region ?? undefined,
    cityId: initial.city_id,
    cityName: initial.city ?? undefined,
    localityId: initial.locality_id,
    localityName: initial.locality ?? undefined,
  });
  const [address, setAddress] = useState(initial.address ?? '');
  const [coordinates, setCoordinates] = useState<Coordinates | null>(initial.coordinates ?? null);

  const continueToDetails = () => {
    if (!countryCode || !address.trim() || !coordinates) {
      Alert.alert('Localisation incomplète', 'Choisissez un pays, renseignez l’adresse puis touchez la carte pour positionner le lieu.');
      return;
    }
    setPlaceForm({
      address: address.trim(),
      // L'arrondissement, quand il est choisi, precise la region : c'est son nom
      // qui situe le mieux le lieu.
      region: area.districtName ?? area.regionName ?? '',
      administrative_area_id: area.administrativeAreaId,
      city: area.cityName ?? '',
      city_id: area.cityId,
      locality: area.localityName ?? '',
      locality_id: area.localityId,
      coordinates,
      manual_address: true,
    });
    setPlaceStep(3);
    router.push('/(create)/suggest-place-details');
  };

  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={continueToDetails} />}>
    <YeyamoFormProgress currentStep={2} totalSteps={4} label="Suggérer un lieu" />
    <YeyamoFormStep title="Où se situe ce lieu ?" description="Les identifiants de géographie proviennent du service Pays Yeyamo ; les coordonnées sont choisies sur la carte.">
      <View className="gap-4">
        <Input label="Pays" value={countryCode ?? ''} placeholder="Choisissez un pays dans vos préférences" editable={false} helperText="Le code pays sélectionné sera envoyé au backend avec la suggestion." />
        <AdministrativeAreaFields countryCode={countryCode} value={area} onChange={setArea} />
        <Input label="Adresse ou indication *" value={address} onChangeText={setAddress} placeholder="Ex. Avenue de la Liberté, entrée principale" multiline maxLength={250} returnKeyType="done" blurOnSubmit={false} />
        <View className="h-60 overflow-hidden rounded-2xl border" style={{ borderColor: colors.border }}>
          <NativeMap provider={PROVIDER_GOOGLE} style={{ flex: 1 }} initialRegion={coordinates ? { ...coordinates, latitudeDelta: 0.08, longitudeDelta: 0.08 } : neutralMapRegion} onPress={(event: { nativeEvent: { coordinate: Coordinates } }) => setCoordinates(event.nativeEvent.coordinate)}>
            {coordinates ? <NativeMarker coordinate={coordinates} pinColor={colors.primary} draggable onDragEnd={(event: { nativeEvent: { coordinate: Coordinates } }) => setCoordinates(event.nativeEvent.coordinate)} /> : null}
          </NativeMap>
          <View className="absolute left-3 right-3 top-3 rounded-xl p-3" style={{ backgroundColor: colors.surfaceGlassStrong }}><Text className="text-xs font-semibold" style={{ color: colors.text }}>{coordinates ? 'Position choisie' : 'Position initiale neutre : touchez la carte pour placer le repère'}</Text></View>
        </View>
      </View>
    </YeyamoFormStep>
  </YeyamoFormScreen>;
}
