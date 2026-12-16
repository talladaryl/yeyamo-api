/**
 * La trace d'un itinéraire, et la distance à vol d'oiseau (C6 R2).
 *
 * <p>Deux fonctions pures, sans dépendance : aucune bibliothèque n'a été
 * ajoutée, conformément à la règle « aucune nouvelle dépendance npm ». L'une
 * décode le format de polyligne encodée de Google — le même depuis 2006, et
 * stable —, l'autre calcule une distance orthodromique quand il n'y a pas de
 * trace du tout.</p>
 *
 * <p>Pourquoi ici et pas dans l'écran : l'écran doit pouvoir être relu sans
 * arithmétique, et ces deux calculs doivent être testables sans monter de carte
 * native. Le harnais les vérifie contre des valeurs connues.</p>
 */

export interface LatLng {
  latitude: number;
  longitude: number;
}

/** Le rayon moyen de la Terre, en mètres : la valeur de l'IUGG. */
const EARTH_RADIUS_METERS = 6_371_008.8;

/**
 * Décode une polyligne encodée en liste de points.
 *
 * <p>Le format : chaque coordonnée est une différence avec la précédente,
 * multipliée par 100 000, puis écrite en base 64 par tranches de cinq bits, le
 * bit 0x20 indiquant qu'une tranche suit. Les valeurs négatives sont codées en
 * complément à deux décalé d'un bit.</p>
 *
 * <p>Une chaîne vide, absente ou tronquée rend un tableau vide plutôt qu'une
 * exception : l'écran bascule alors sur son repli à vol d'oiseau, ce qui est
 * exactement le comportement voulu pour une trace inexploitable.</p>
 */
export function decodePolyline(encoded?: string | null): LatLng[] {
  if (typeof encoded !== 'string' || encoded.length === 0) return [];

  const points: LatLng[] = [];
  let index = 0;
  let latitude = 0;
  let longitude = 0;

  while (index < encoded.length) {
    const latitudeDelta = nextValue();
    if (latitudeDelta === null) break;
    const longitudeDelta = nextValue();
    if (longitudeDelta === null) break;
    latitude += latitudeDelta;
    longitude += longitudeDelta;
    points.push({ latitude: latitude / 1e5, longitude: longitude / 1e5 });
  }

  return points;

  /** Une valeur, ou null si la chaîne s'arrête au milieu. */
  function nextValue(): number | null {
    let result = 0;
    let shift = 0;
    let byte = 0;
    do {
      if (index >= encoded!.length) return null;
      byte = encoded!.charCodeAt(index++) - 63;
      if (byte < 0) return null;
      result |= (byte & 0x1f) << shift;
      shift += 5;
    } while (byte >= 0x20);
    // Bit de poids faible à 1 : la valeur est négative.
    return (result & 1) !== 0 ? ~(result >> 1) : result >> 1;
  }
}

/** Vrai quand la coordonnée est utilisable sur une carte. */
export function isUsableCoordinate(point?: Partial<LatLng> | null): point is LatLng {
  if (!point) return false;
  const { latitude, longitude } = point;
  return typeof latitude === 'number' && typeof longitude === 'number'
    && Number.isFinite(latitude) && Number.isFinite(longitude)
    && Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180;
}

/**
 * La distance orthodromique entre deux points, en mètres.
 *
 * <p>C'est le repli de l'écran de trajet : quand le serveur ne peut pas rendre
 * d'itinéraire — budget épuisé, fournisseur muet —, la carte trace une ligne
 * droite et l'annonce comme telle. Une distance à vol d'oiseau honnête vaut
 * mieux qu'un écran vide, et mieux encore qu'une route inventée.</p>
 */
export function haversineMeters(from: LatLng, to: LatLng): number {
  const toRadians = (degrees: number) => (degrees * Math.PI) / 180;
  const deltaLatitude = toRadians(to.latitude - from.latitude);
  const deltaLongitude = toRadians(to.longitude - from.longitude);
  const a = Math.sin(deltaLatitude / 2) ** 2
    + Math.cos(toRadians(from.latitude)) * Math.cos(toRadians(to.latitude))
      * Math.sin(deltaLongitude / 2) ** 2;
  return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1, Math.sqrt(a)));
}

/**
 * La région qui contient tous les points, avec une marge.
 *
 * <p>Sans cela, la carte s'ouvre centrée sur l'origine et le reste du trajet
 * sort de l'écran : il faut pincer pour voir où l'on va.</p>
 */
export function regionFor(points: LatLng[], paddingRatio = 0.25): {
  latitude: number; longitude: number; latitudeDelta: number; longitudeDelta: number;
} | null {
  const usable = points.filter(isUsableCoordinate);
  if (usable.length === 0) return null;

  let minLatitude = usable[0].latitude;
  let maxLatitude = usable[0].latitude;
  let minLongitude = usable[0].longitude;
  let maxLongitude = usable[0].longitude;
  for (const point of usable) {
    minLatitude = Math.min(minLatitude, point.latitude);
    maxLatitude = Math.max(maxLatitude, point.latitude);
    minLongitude = Math.min(minLongitude, point.longitude);
    maxLongitude = Math.max(maxLongitude, point.longitude);
  }

  // Un plancher de delta : deux points très proches donneraient un zoom absurde.
  const latitudeDelta = Math.max((maxLatitude - minLatitude) * (1 + paddingRatio), 0.01);
  const longitudeDelta = Math.max((maxLongitude - minLongitude) * (1 + paddingRatio), 0.01);
  return {
    latitude: (minLatitude + maxLatitude) / 2,
    longitude: (minLongitude + maxLongitude) / 2,
    latitudeDelta,
    longitudeDelta,
  };
}
