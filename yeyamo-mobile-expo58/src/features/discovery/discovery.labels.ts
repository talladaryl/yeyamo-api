import type { DiscoveryType } from './discovery.types';

/**
 * Le nom lisible d'un type de découverte (P1 a, côté mobile).
 *
 * <p><strong>Le défaut corrigé.</strong> La liste de résultats de la recherche
 * affichait `item.type` brut — « PLACE », « ARTWORK », « CULTURE » — et une ligne
 * de localisation faite de `city · regionCode · countryCode`, soit
 * « Yaoundé 2 · 02 · CM ». Ce sont des codes de base de données ; ils ne sont pas
 * écrits pour être lus. C'est le même défaut que les codes bruts du planificateur
 * (P3), au même endroit de l'application.</p>
 *
 * <p>Un type inconnu rend « Découverte » plutôt que son code : mieux vaut un mot
 * générique qu'un identifiant technique affiché à quelqu'un.</p>
 */
const DISCOVERY_TYPE_LABELS: Record<DiscoveryType, string> = {
  DESTINATION: 'Destination',
  PLACE: 'Lieu',
  EXPERIENCE: 'Expérience',
  EVENT: 'Événement',
  CONTENT: 'Publication',
  ARTWORK: 'Œuvre',
  ARTISAN: 'Artisan',
  CULTURE: 'Culture',
  LANGUAGE: 'Langue',
  TRADITION: 'Tradition',
};

export function discoveryTypeLabel(type: string | null | undefined): string {
  const key = typeof type === 'string' ? type.trim().toUpperCase() : '';
  return DISCOVERY_TYPE_LABELS[key as DiscoveryType] ?? 'Découverte';
}

/** Les types couverts : sert au harnais, pour qu'aucun n'échappe au tableau. */
export const LABELLED_DISCOVERY_TYPES = Object.keys(DISCOVERY_TYPE_LABELS);
