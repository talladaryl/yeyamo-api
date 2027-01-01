import { useTypedT } from '@/features/language/useT';
import { useRef, useState } from 'react';
import { ActivityIndicator, Alert, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { Icon } from '@/components/ui/Icon';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { NativeMap, NativeMarker, PROVIDER_GOOGLE } from '@/components/maps/NativeMap';
import { Input } from '@/components/ui/Input';
import { AdministrativeAreaFields, type AdministrativeAreaSelection } from '@/features/country/components/AdministrativeAreaFields';
import { useCountryStore } from '@/features/country/country.store';
import { useCreateStore } from '@/features/create/create.store';
import { useThemeStore } from '@/features/theme/theme.store';
import { useLocation } from '@/hooks/useLocation';

type Coordinates = { latitude: number; longitude: number };
const neutralMapRegion = { latitude: 0, longitude: 0, latitudeDelta: 80, longitudeDelta: 80 };

export default function SuggestPlaceStep2Screen() {
  const translate = useTypedT();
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

  const location = useLocation();

  /**
   * Prend la position de l'appareil, et ne bloque rien si elle est refusée
   * (G2.2, R23).
   *
   * <p>`useLocation` explique déjà le refus — autorisation refusée, réglages à
   * ouvrir, position indisponible — et rend `null` sans lever. Il n'y a donc rien
   * à rattraper ici : l'écran affiche le message du crochet et le formulaire
   * reste utilisable.</p>
   */
  const takeCurrentPosition = async () => {
    const current = await location.requestLocation();
    if (current) setCoordinates({ latitude: current.latitude, longitude: current.longitude });
  };

  /**
   * Passe à l'étape suivante — G2.2, LA correction de R23.
   *
   * <p><strong>Le défaut.</strong> La condition exigeait `coordinates`, et le
   * message disait « touchez la carte pour positionner le lieu » : sans un geste
   * sur la carte, on ne pouvait PAS avancer. Or une suggestion de lieu vient
   * souvent de quelqu'un qui n'est pas sur place, et refuser la permission de
   * localisation enfermait le formulaire.</p>
   *
   * <p><strong>Ce que la position devient.</strong> Facultative, comme à la
   * création d'un événement : l'adresse et la zone administrative suffisent à
   * situer le lieu, et la modération tranchera. Les deux chemins restent offerts
   * — « utiliser ma position » ou la carte — mais aucun n'est imposé.</p>
   */
  const continueToDetails = () => {
    if (!countryCode || !address.trim()) {
      Alert.alert(translate('create.incompleteLocation'), translate('create.chooseACountryAndEnterTheAddress'));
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
      // G2.2. ABSENTE quand elle n'a pas ete donnee : la suggestion part quand
      // meme. Le magasin attend `undefined`, pas `null`.
      coordinates: coordinates ?? undefined,
      manual_address: true,
    });
    setPlaceStep(3);
    router.push('/(create)/suggest-place-details');
  };

  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={continueToDetails} />}>
    <YeyamoFormProgress currentStep={2} totalSteps={4} label={translate('create.suggestPlace')} />
    <YeyamoFormStep title={translate('create.whereIsThisPlace')} description={translate('create.yeyamoSuppliesTheGeographicDetailsYouCan')}>
      <View className="gap-4">
        <Input label={translate('adventure.country')} value={countryCode ?? ''} placeholder={translate('create.chooseACountryInYourPreferences')} editable={false} helperText={translate('create.theSelectedCountryCodeWillBeSent')} />
        <AdministrativeAreaFields countryCode={countryCode} value={area} onChange={setArea} />
        <Input label={translate('create.addressOrDirections')} value={address} onChangeText={setAddress} placeholder={translate('create.eGAvenueDeLaLibertMain')} multiline maxLength={250} returnKeyType="done" blurOnSubmit={false} />
        <View className="h-60 overflow-hidden rounded-2xl border" style={{ borderColor: colors.border }}>
          <NativeMap provider={PROVIDER_GOOGLE} style={{ flex: 1 }} initialRegion={coordinates ? { ...coordinates, latitudeDelta: 0.08, longitudeDelta: 0.08 } : neutralMapRegion} onPress={(event: { nativeEvent: { coordinate: Coordinates } }) => setCoordinates(event.nativeEvent.coordinate)}>
            {coordinates ? <NativeMarker coordinate={coordinates} pinColor={colors.primary} draggable onDragEnd={(event: { nativeEvent: { coordinate: Coordinates } }) => setCoordinates(event.nativeEvent.coordinate)} /> : null}
          </NativeMap>
          <View className="absolute left-3 right-3 top-3 rounded-xl p-3" style={{ backgroundColor: colors.surfaceGlassStrong }}><Text className="text-xs font-semibold" style={{ color: colors.text }}>{coordinates ? translate('create.selectedLocation') : translate('create.optionalLocationTapTheMapOrUse')}</Text></View>
        </View>
        {/*
          G2.2 (R23). Le MEME choix qu'a la creation d'un evenement : « utiliser
          ma position », ou la carte, ou rien du tout. Un refus de permission
          affiche la raison rendue par `useLocation` et laisse le formulaire
          utilisable -- c'etait tout le defaut.
        */}
        <TouchableOpacity
          onPress={() => { void takeCurrentPosition(); }}
          disabled={location.isLoading}
          accessibilityRole="button"
          accessibilityLabel={translate('create.useMyCurrentLocation')}
          className="flex-row items-center gap-3 rounded-2xl border p-4"
          style={{ borderColor: colors.border, backgroundColor: colors.surface, opacity: location.isLoading ? 0.6 : 1 }}
        >
          {location.isLoading
            ? <ActivityIndicator color={colors.primary} />
            : <Icon library="ionicons" name="locate" size={18} color={colors.primary} />}
          <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('create.useMyLocation')}</Text>
        </TouchableOpacity>
        {location.error ? <View className="gap-2">
          <Text className="text-xs leading-5" style={{ color: colors.textSecondary }}>{location.error}</Text>
          {location.settingsRequired ? <TouchableOpacity
            onPress={location.openSettings}
            accessibilityRole="button"
            accessibilityLabel={translate('explore.home.openLocationSettings')}
            className="self-start rounded-xl border px-4 py-2"
            style={{ borderColor: colors.border }}
          >
            <Text className="text-xs font-bold" style={{ color: colors.primary }}>{translate('create.openSettings')}</Text>
          </TouchableOpacity> : null}
          {/* Et la suite reste possible : la position n'est pas obligatoire. */}
          <Text className="text-xs leading-5" style={{ color: colors.textMuted }}>
            {translate('create.youCanContinueWithoutCoordinatesTheAddress')}
          </Text>
        </View> : null}
      </View>
    </YeyamoFormStep>
  </YeyamoFormScreen>;
}
