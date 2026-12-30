import { useMemo } from 'react';
import { Text, View } from 'react-native';
import { FormSelect } from '@/components/ui/FormSelect';
import { districtsOf, regionsOf } from '@/features/country/area-search';
import {
  useCountryAdministrativeAreas,
  useCountryCities,
  useCountryLocalities,
} from '@/features/country/country.hooks';
import { isAdministrativeDescendant } from '@/features/country/country.geography';
import { useThemeStore } from '@/features/theme/theme.store';

/** Ce que l'écran retient de la localisation administrative. */
export type AdministrativeAreaSelection = {
  regionId?: string;
  regionName?: string;
  districtId?: string;
  districtName?: string;
  /** La zone qui filtre les villes : l'arrondissement s'il est choisi, la région sinon. */
  administrativeAreaId?: string;
  cityId?: string;
  cityName?: string;
  localityId?: string;
  localityName?: string;
};

/**
 * L'enchaînement administratif, LE MÊME PARTOUT (F4 b).
 *
 * <p><strong>Pourquoi un composant et non quatre listes recopiées.</strong>
 * Région, arrondissement, ville, localité forment une cascade : changer de région
 * doit vider l'arrondissement, la ville et la localité, et chaque niveau ne
 * propose que ce qui descend du précédent. F4.2 n'avait posé cet enchaînement
 * que dans la suggestion de lieu ; les autres écrans proposaient une ville sans
 * région, ou une liste à plat. Recopier la cascade dans chacun, c'était garantir
 * qu'un écran l'applique de travers.</p>
 *
 * <p>Le composant porte la cascade, les requêtes et les libellés ; l'écran ne
 * garde que ce qu'il envoie au serveur. Tous passent par le même `FormSelect`,
 * donc par la même recherche insensible aux accents.</p>
 *
 * <p>Les arrondissements sont les FEUILLES de la région : « Mfoundi », qui est un
 * département, n'apparaît pas à côté de « Yaoundé 1 » (voir `districtsOf`).</p>
 */
export function AdministrativeAreaFields({
  countryCode,
  value,
  onChange,
  includeLocality = true,
  required = false,
}: {
  countryCode: string | null;
  value: AdministrativeAreaSelection;
  onChange: (next: AdministrativeAreaSelection) => void;
  /** Le quartier n'a de sens que là où l'adresse est précise. */
  includeLocality?: boolean;
  required?: boolean;
}) {
  const colors = useThemeStore((state) => state.colors);
  const administrativeAreas = useCountryAdministrativeAreas(countryCode);
  const cities = useCountryCities(countryCode);
  const localities = useCountryLocalities(value.cityId ?? null);

  /*
   * Memorise : `data ?? []` rend un TABLEAU NEUF a chaque rendu quand la requete
   * n'a pas encore repondu, et les trois listes qui en dependent se
   * recalculeraient a chaque fois -- pour des centaines de zones.
   */
  const areas = useMemo(() => administrativeAreas.data ?? [], [administrativeAreas.data]);
  const regions = useMemo(() => regionsOf(areas), [areas]);
  const districts = useMemo(() => districtsOf(areas, value.regionId), [areas, value.regionId]);

  /*
   * Les villes se rattachent a leur parent DIRECT (Mfoundi), pas a la region.
   * La descendance est donc testee sur toute la chaine, exactement comme avant
   * ce regroupement.
   */
  const parents = useMemo(() => new Map(areas.map((area) => [area.id, area.parentId])), [areas]);
  const availableCities = useMemo(
    () => (cities.data ?? []).filter((city) => city.active
      && isAdministrativeDescendant(city.administrativeAreaId, value.administrativeAreaId, parents)),
    [cities.data, parents, value.administrativeAreaId],
  );

  /** Changer de région vide tout ce qui en dépend. */
  const changeRegion = (id: string) => {
    const selected = regions.find((item) => item.id === id);
    onChange({
      regionId: selected?.id,
      regionName: selected?.name,
      administrativeAreaId: selected?.id,
    });
  };

  /** L'arrondissement précise la région : il devient la zone qui filtre les villes. */
  const changeDistrict = (id: string) => {
    const selected = districts.find((item) => item.id === id);
    if (!selected) return;
    onChange({
      regionId: value.regionId,
      regionName: value.regionName,
      districtId: selected.id,
      districtName: selected.name,
      administrativeAreaId: selected.id,
    });
  };

  const changeCity = (id: string) => {
    const selected = availableCities.find((item) => item.id === id);
    if (!selected) return;
    onChange({
      ...value,
      cityId: selected.id,
      cityName: selected.name,
      localityId: undefined,
      localityName: undefined,
    });
  };

  const changeLocality = (id: string) => {
    const selected = (localities.data ?? []).find((item) => item.id === id);
    if (!selected) return;
    onChange({ ...value, localityId: selected.id, localityName: selected.name });
  };

  const suffix = required ? '' : ' (facultatif)';
  return <View>
    <FormSelect
      label={`Région${suffix}`}
      required={required}
      value={value.regionId}
      options={regions.map((item) => ({ label: item.name, value: item.id }))}
      placeholder={administrativeAreas.isLoading ? 'Chargement…' : 'Choisir une région'}
      onChange={changeRegion}
    />
    <FormSelect
      label={`Arrondissement${suffix}`}
      value={value.districtId}
      options={districts.map((item) => ({ label: item.name, value: item.id }))}
      placeholder={!value.regionId ? 'Choisissez d’abord une région' : 'Choisir un arrondissement'}
      onChange={changeDistrict}
    />
    {administrativeAreas.isError ? <Text className="-mt-3 mb-4 text-xs" style={{ color: colors.textSecondary }}>Les zones administratives sont momentanément indisponibles. Elles restent facultatives.</Text> : null}
    <FormSelect
      label={`Ville${suffix}`}
      required={required}
      value={value.cityId}
      options={availableCities.map((item) => ({ label: item.name, value: item.id }))}
      placeholder={cities.isLoading ? 'Chargement des villes…' : 'Choisir une ville'}
      onChange={changeCity}
    />
    {cities.isError ? <Text className="-mt-3 mb-4 text-xs" style={{ color: colors.textSecondary }}>Les villes sont momentanément indisponibles.</Text> : null}
    {includeLocality ? <FormSelect
      label="Quartier / localité (facultatif)"
      value={value.localityId}
      options={(localities.data ?? []).filter((item) => item.active).map((item) => ({ label: item.name, value: item.id }))}
      placeholder={!value.cityId ? 'Choisissez d’abord une ville' : localities.isLoading ? 'Chargement des localités…' : 'Choisir une localité'}
      onChange={changeLocality}
    /> : null}
  </View>;
}
