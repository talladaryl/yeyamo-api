/**
 * La position, arrondie avant de quitter le téléphone (H2 3.5).
 *
 * <p><strong>Ce que cela ferme.</strong> `useNearbyPlaces` envoyait la latitude
 * et la longitude BRUTES, à la précision du capteur — soit quelques mètres. Une
 * requête « lieux proches » suffisait donc à situer quelqu'un dans sa rue, et
 * cette précision n'apporte rien : le rayon de recherche se compte en kilomètres.
 * La bonne précision est celle dont la fonctionnalité a besoin, pas celle que le
 * capteur sait produire.</p>
 *
 * <p><strong>La règle.</strong> Deux décimales, soit un pas de 0,01° : environ
 * 1,1 km en latitude partout, et 1,1 km en longitude à la latitude de Douala
 * (4° N). La position rendue est donc celle d'un carré d'environ un kilomètre de
 * côté — assez pour trier des lieux par distance, trop grossier pour désigner une
 * adresse.</p>
 *
 * <p><strong>Pourquoi un module à part.</strong> C'est la seule chose qui décide
 * de ce que le serveur apprend d'une position, et elle se teste sans réseau ni
 * capteur : bornes, signes, valeurs absurdes.</p>
 */

/** Le pas de l'arrondi, en degrés. */
export const COARSE_STEP = 0.01;

/** Ce que ce pas représente au sol, en kilomètres, à l'équateur. */
export const COARSE_PRECISION_KM = 1.11;

export interface Position {
  latitude: number;
  longitude: number;
}

/**
 * La même position, arrondie au pas de {@link COARSE_STEP}.
 *
 * @returns `null` pour une entrée absente ou illisible : l'appelant n'envoie alors
 *     aucune position, plutôt qu'une position fausse.
 */
export function coarsePosition(position: Position | null | undefined): Position | null {
  if (!position) return null;
  const { latitude, longitude } = position;
  if (!Number.isFinite(latitude) || !Number.isFinite(longitude)) return null;
  // Hors de la Terre : une donnee abimee, pas une position.
  if (Math.abs(latitude) > 90 || Math.abs(longitude) > 180) return null;
  return {
    latitude: round(latitude),
    longitude: round(longitude),
  };
}

/**
 * Arrondi au centième, sans la dérive du flottant et SANS biais d'hémisphère.
 *
 * <p>Deux pièges, et chacun fausse la cellule :</p>
 * <ul>
 *   <li>`Math.round(4.055 * 100) / 100` rend 4.05 et non 4.06 — la
 *       multiplication par 100 perd le dernier bit. Passer par la notation
 *       exponentielle l'évite, et garde le résultat identique d'un appareil à
 *       l'autre, ce qui compte puisque cette valeur sert de clé de cache ;</li>
 *   <li>`Math.round` arrondit les demis vers +∞ : `-4.055` donnait `-4.05` quand
 *       `4.055` donnait `4.06`. Deux points symétriques de l'équateur tombaient
 *       donc dans des cellules décalées l'une par rapport à l'autre. On arrondit
 *       la VALEUR ABSOLUE, puis on remet le signe.</li>
 * </ul>
 */
function round(value: number): number {
  const sign = value < 0 ? -1 : 1;
  const shifted = Number(`${Math.abs(value)}e2`);
  return sign * Number(`${Math.round(shifted)}e-2`);
}

/** Vrai quand deux positions tombent dans le même carré d'environ 1 km. */
export function sameCoarseCell(a: Position | null, b: Position | null): boolean {
  const first = coarsePosition(a);
  const second = coarsePosition(b);
  if (!first || !second) return first === second;
  return first.latitude === second.latitude && first.longitude === second.longitude;
}
