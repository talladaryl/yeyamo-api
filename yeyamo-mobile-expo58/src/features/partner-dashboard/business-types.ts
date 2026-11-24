/**
 * Les onze types de partenaire du serveur (`BusinessType`), avec leur libellé
 * français. C'est le seul endroit où ces libellés existent : l'inscription,
 * l'étape 1 du dossier et tout écran qui affiche le type lisent ici.
 */
export const BUSINESS_TYPES = [
  { value: 'INDIVIDUAL', label: 'Particulier' },
  { value: 'ARTISAN', label: 'Artisan' },
  { value: 'ARTIST', label: 'Artiste' },
  { value: 'CULTURAL_EXPERT', label: 'Guide ou expert culturel' },
  { value: 'COMPANY', label: 'Entreprise' },
  { value: 'BUSINESS', label: 'Commerce' },
  { value: 'TOURISM_OPERATOR', label: 'Opérateur touristique' },
  { value: 'ASSOCIATION', label: 'Association' },
  { value: 'CULTURAL_ASSOCIATION', label: 'Association culturelle' },
  { value: 'MUSEUM', label: 'Musée' },
  { value: 'PUBLIC_ORGANIZATION', label: 'Organisme public' },
] as const;

export type BusinessType = (typeof BUSINESS_TYPES)[number]['value'];

export function businessTypeLabel(value: string | null | undefined): string {
  return BUSINESS_TYPES.find((type) => type.value === value)?.label ?? '—';
}
