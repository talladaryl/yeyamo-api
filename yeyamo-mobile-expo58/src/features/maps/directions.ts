import type { Href } from 'expo-router';

/**
 * L'adresse de l'écran de trajet interne (C6 R2).
 *
 * <p>Ce module ouvrait l'application de cartes du téléphone — Apple Maps sur
 * iOS, Google Maps sur Android — parce qu'aucun écran de trajet n'existait dans
 * YeYamo. Décision de Daryl en C6 : l'itinéraire reste dans YeYamo. Partir vers
 * une application tierce faisait perdre la sortie, le groupe, la conversation :
 * la personne revenait par le bouton « retour » du système, parfois sur un écran
 * rechargé.</p>
 *
 * <p>Le calcul, lui, se fait côté serveur : {@code GET /api/v1/geo/route}. La clé
 * Google ne quitte jamais le serveur, et rien de ce module n'y touche — il ne
 * construit qu'une adresse d'écran.</p>
 */

export type DirectionsTarget = {
  latitude: number | null | undefined;
  longitude: number | null | undefined;
  /** Le nom du lieu, affiché comme libellé de la destination. */
  label?: string | null;
  /**
   * Un point de départ imposé, au lieu de la position de la personne.
   *
   * <p>Sert à la création de sortie : l'organisateur compare un lieu envisagé à
   * un point de départ qu'il choisit, et qui n'est pas forcément le sien.</p>
   */
  origin?: { latitude: number | null | undefined; longitude: number | null | undefined } | null;
};

/** Vrai quand la coordonnée est utilisable comme destination. */
export function isUsable(target: Pick<DirectionsTarget, 'latitude' | 'longitude'>): boolean {
  const { latitude, longitude } = target;
  return typeof latitude === 'number' && typeof longitude === 'number'
    && Number.isFinite(latitude) && Number.isFinite(longitude)
    && Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180;
}

/**
 * L'adresse de l'écran de trajet, ou `null` quand la position est inconnue.
 *
 * <p>`null` et non une adresse qui mènerait à un écran vide : l'appelant masque
 * alors son bouton, ce qui vaut mieux qu'un bouton qui ne donne rien. C'est la
 * règle « aucune option de menu sans action implémentée de bout en bout ».</p>
 */
export function routeScreenHref(target: DirectionsTarget): Href | null {
  if (!isUsable(target)) return null;

  const parameters = new URLSearchParams({
    destinationLat: String(target.latitude),
    destinationLng: String(target.longitude),
  });
  const label = target.label?.trim();
  if (label) parameters.set('label', label);
  if (target.origin && isUsable(target.origin)) {
    parameters.set('originLat', String(target.origin.latitude));
    parameters.set('originLng', String(target.origin.longitude));
  }

  return `/(maps)/route?${parameters.toString()}` as Href;
}
