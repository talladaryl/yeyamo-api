/**
 * La distance jusqu'a un lieu, ecrite en francais (T2-B 5.1).
 *
 * <p>`GET /places/nearby` rend desormais `distanceKm` — un nombre en
 * kilometres, arrondi au dixieme par le serveur. Il reste a l'ecrire comme on
 * le dit : en metres sous le kilometre, avec une virgule decimale au-dessus, et
 * sans decimale inutile a partir de dix kilometres.</p>
 *
 * <p>Rien ici n'est journalise : la distance est une donnee de position, elle
 * ne sort pas de l'ecran.</p>
 */
export function formatDistanceFr(distanceKm: number | null | undefined): string | null {
  if (distanceKm == null || !Number.isFinite(distanceKm) || distanceKm < 0) return null;

  // Sous le kilometre : des metres, arrondis a 50 m pres. « a 850 m », jamais
  // « a 0,8 km » ni « a 847 m » — cette precision serait fausse et indiscrete.
  if (distanceKm < 1) {
    const metres = Math.max(50, Math.round((distanceKm * 1000) / 50) * 50);
    return `à ${metres} m`;
  }

  // A partir de dix kilometres, la decimale n'apporte rien.
  if (distanceKm >= 10) return `à ${Math.round(distanceKm)} km`;

  const rounded = Math.round(distanceKm * 10) / 10;
  return `à ${String(rounded).replace('.', ',')} km`;
}

/**
 * Le rayon reellement envoye au serveur, en kilometres.
 *
 * <p>Le profil accepte 1 a 500 km (`local_radius_km`), mais
 * `GET /places/nearby` refuse au-dela de 100 (`@DecimalMax("100")`) : sans
 * cette borne, un rayon de 200 km enregistre dans le profil ferait repondre 400
 * au lieu d'afficher des lieux. Sans valeur enregistree, 25 km.</p>
 */
export const DEFAULT_LOCAL_RADIUS_KM = 25;
export const MAX_NEARBY_RADIUS_KM = 100;

export function nearbyRadiusKm(localRadiusKm: number | null | undefined): number {
  if (localRadiusKm == null || !Number.isFinite(localRadiusKm) || localRadiusKm < 1) {
    return DEFAULT_LOCAL_RADIUS_KM;
  }
  return Math.min(Math.round(localRadiusKm), MAX_NEARBY_RADIUS_KM);
}
