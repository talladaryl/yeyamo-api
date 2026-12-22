/**
 * CP 5.2 — déduire la région et la ville d'une adresse choisie.
 *
 * <p>Constat de Daryl : l'étape 1 demandait une « Localisation générale »
 * (« Ex. Douala, Cameroun »), puis l'étape 2 redemandait l'adresse exacte, la
 * région et la ville. Trois saisies pour un seul lieu.</p>
 *
 * <p>`ResolvedAddress` ne porte <strong>aucun composant d'adresse</strong> : ni
 * région, ni ville, seulement un libellé et des coordonnées. Le préremplissage
 * travaille donc sur ces deux-là, et dans cet ordre :</p>
 * <ol>
 *   <li>le <strong>nom</strong> d'une ville du référentiel apparaît dans le
 *       libellé — c'est le cas quand Google nomme la ville ;</li>
 *   <li>sinon, la ville du référentiel la plus <strong>proche</strong>, dans un
 *       rayon raisonnable : une adresse de quartier ne nomme pas toujours sa
 *       ville, mais elle en est à quelques kilomètres.</li>
 * </ol>
 *
 * <p>Aucun des deux n'aboutit : rien n'est prérempli, et les deux listes
 * déroulantes restent à remplir à la main. Jamais de valeur devinée : une région
 * fausse enverrait le lieu à l'autre bout du pays.</p>
 *
 * <p>Sans React ni react-native : le harnais exerce cette logique directement.</p>
 */
import { haversineMeters } from '@/utils/polyline';

/** Une ville du référentiel, réduite à ce qui sert au rapprochement. */
export type ReferenceCity = {
  id: string;
  name: string;
  regionId: number;
  latitude?: number | null;
  longitude?: number | null;
};

/** Ce que le rapprochement a trouvé, et comment. */
export type LocationMatch = {
  regionId: number;
  cityId: string;
  /** `name` : la ville est nommée dans l'adresse. `nearest` : la plus proche. */
  by: 'name' | 'nearest';
};

/**
 * La distance au-delà de laquelle on ne préremplit plus.
 *
 * <p>60 km : de quoi couvrir une adresse de périphérie sans jamais rattacher un
 * lieu à la ville d'une autre région. Douala–Yaoundé fait 194 km, Douala–Edéa
 * 56 km : le seuil distingue bien les deux cas.</p>
 */
export const NEAREST_CITY_LIMIT_METRES = 60_000;

/** Minuscules, sans accents : « Yaoundé » et « yaounde » se rapprochent. */
export function normalizePlaceName(value: string): string {
  return value
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .trim();
}

/**
 * Vrai si ce nom de ville apparaît comme un MOT du libellé.
 *
 * <p>Par mot, et non par simple inclusion : « Buéa » est contenu dans d'autres
 * suites de lettres, et « Limbe » l'est dans « Limbé-Est ». Le découpage sur les
 * séparateurs d'adresse évite de rapprocher deux villes sans rapport.</p>
 */
export function addressNamesCity(formattedAddress: string, cityName: string): boolean {
  const haystack = normalizePlaceName(formattedAddress);
  const needle = normalizePlaceName(cityName);
  if (!needle) return false;
  return haystack
    .split(/[^a-z0-9]+/)
    .filter(Boolean)
    .join(' ')
    .split(' ')
    .some((word, index, words) => {
      const parts = needle.split(/[^a-z0-9]+/).filter(Boolean);
      return parts.every((part, offset) => words[index + offset] === part);
    });
}

/**
 * La région et la ville à proposer pour cette adresse, ou null.
 *
 * @param address le libellé et la position retenus par l'AddressPicker
 * @param cities le référentiel servi par `GET /cities/region/{id}`, toutes
 *   régions confondues
 */
export function matchRegionAndCity(
  address: { formattedAddress?: string | null; latitude?: number | null; longitude?: number | null } | null,
  cities: readonly ReferenceCity[],
): LocationMatch | null {
  if (!address || cities.length === 0) return null;

  const label = typeof address.formattedAddress === 'string' ? address.formattedAddress : '';
  if (label) {
    // La ville la plus précise d'abord : « Limbe » avant « Buéa » si les deux
    // apparaissent, en préférant le nom le plus long.
    const named = cities
      .filter((city) => addressNamesCity(label, city.name))
      .sort((left, right) => right.name.length - left.name.length)[0];
    if (named) return { regionId: named.regionId, cityId: named.id, by: 'name' };
  }

  const latitude = address.latitude;
  const longitude = address.longitude;
  if (typeof latitude !== 'number' || typeof longitude !== 'number'
      || !Number.isFinite(latitude) || !Number.isFinite(longitude)) {
    return null;
  }

  let closest: ReferenceCity | null = null;
  let closestMetres = Number.POSITIVE_INFINITY;
  for (const city of cities) {
    if (typeof city.latitude !== 'number' || typeof city.longitude !== 'number') continue;
    const metres = haversineMeters(
      { latitude, longitude },
      { latitude: city.latitude, longitude: city.longitude },
    );
    if (metres < closestMetres) {
      closestMetres = metres;
      closest = city;
    }
  }
  if (!closest || closestMetres > NEAREST_CITY_LIMIT_METRES) return null;
  return { regionId: closest.regionId, cityId: closest.id, by: 'nearest' };
}
