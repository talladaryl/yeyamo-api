import type { AppLanguage } from '@/features/language/language.mapping';
import { categoryLabel } from './place-cover';
import type { PlaceCategoryReference } from './places.api';

/**
 * The category endpoint is the only production source. Keeping the mapping
 * here makes both public and partner forms apply the same active-only rule.
 */
export function toActivePlaceCategoryOptions(
  categories: readonly PlaceCategoryReference[],
  language?: AppLanguage,
) {
  return categories
    .filter((category) => category.active)
    // T2b.1 : le libelle suit la langue, par le SLUG ; le nom du serveur reste
    // le repli, pour une categorie que le mobile ne connait pas encore.
    /*
     * `name` est RENDU en plus du libelle. Raison : `suggest-place-step1.tsx`
     * envoie au serveur la valeur de l'option, et il prenait le libelle. Si le
     * libelle change de langue, la DONNEE envoyee change avec lui -- un
     * utilisateur anglophone aurait suggere la categorie « Hotel » au lieu de
     * « Hôtel ». Le nom du serveur reste donc disponible, et c'est lui que cet
     * ecran envoie.
     */
    .map((category) => ({
      label: categoryLabel(category, language),
      value: String(category.id),
      name: category.name,
    }));
}
