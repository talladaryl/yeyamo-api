import * as SecureStore from 'expo-secure-store';

/**
 * La demande d'autorisation de localisation d'Explorer : une seule fois (H2 3.5).
 *
 * <p><strong>Ce que cela change.</strong> « Près de vous » n'arrivait qu'après un
 * APPUI sur « Utiliser ma position » : une personne qui ne remarquait pas le
 * bandeau ne voyait jamais les lieux proches d'elle, alors qu'elle avait ouvert
 * Explorer précisément pour cela. La permission est désormais demandée à la
 * première ouverture, et la liste se charge seule dès qu'elle est accordée.</p>
 *
 * <p><strong>Une seule fois, et c'est tenu ici.</strong> Redemander à chaque
 * ouverture serait du harcèlement, et Android finit par ignorer une demande
 * répétée. Ce module garde la trace du fait que la question A ÉTÉ POSÉE -- pas de
 * la réponse, qui appartient au système et peut changer dans ses réglages.</p>
 *
 * <p><strong>Ce qui n'est pas gardé.</strong> Aucune position, jamais : ni ici,
 * ni ailleurs sur le téléphone. Seul un drapeau « déjà demandé ».</p>
 */

const STORAGE_KEY = 'yeyamo-explore-location-asked-v1';

/** La phrase affichée avant la demande du système, pour qu'elle ait un sens. */
export const LOCATION_RATIONALE =
  'Yeyamo utilise votre position pour vous montrer les lieux les plus proches. '
  + 'Elle est arrondie à environ un kilomètre avant d’être envoyée, et n’est jamais conservée.';

export async function hasAskedForLocation(): Promise<boolean> {
  try {
    return (await SecureStore.getItemAsync(STORAGE_KEY)) === 'true';
  } catch {
    // Un magasin indisponible ne doit pas faire redemander en boucle : on se
    // comporte comme si la question avait ete posee.
    return true;
  }
}

export async function rememberLocationAsked(): Promise<void> {
  try {
    await SecureStore.setItemAsync(STORAGE_KEY, 'true');
  } catch {
    // Sans trace, la question pourra etre reposee a la prochaine ouverture.
    // C'est le moindre mal : mieux vaut une question de trop qu'une
    // fonctionnalite qui ne s'active jamais.
  }
}

/**
 * Le repli quand la position n'est pas disponible : la RÉGION, puis le PAYS.
 *
 * <p>Jamais rien d'autre : une ville n'est pas un repli utilisable quand le
 * profil n'en a pas, et c'était le seul repli en place -- d'où une section vide
 * pour tout compte sans ville.</p>
 */
export type NearbyScope =
  | { kind: 'position' }
  | { kind: 'region'; regionCode: string }
  | { kind: 'country'; countryCode: string }
  | { kind: 'none' };

export function nearbyScope(input: {
  hasPosition: boolean;
  regionCode?: string | null;
  countryCode?: string | null;
}): NearbyScope {
  if (input.hasPosition) return { kind: 'position' };
  const region = input.regionCode?.trim();
  if (region) return { kind: 'region', regionCode: region };
  const country = input.countryCode?.trim();
  if (country) return { kind: 'country', countryCode: country };
  return { kind: 'none' };
}

/** Ce que la section annonce, selon ce sur quoi elle s'appuie. */
export function nearbyScopeLabel(scope: NearbyScope, radiusKm: number): string | null {
  switch (scope.kind) {
    case 'position':
      return `Dans un rayon de ${radiusKm} km autour de vous`;
    case 'region':
      return 'Dans votre région';
    case 'country':
      return 'Dans votre pays';
    default:
      return null;
  }
}
