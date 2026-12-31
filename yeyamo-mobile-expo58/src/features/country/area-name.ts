import type { AppLanguage } from '@/features/language/language.mapping';

/**
 * Le nom d'une zone administrative, dans la langue de l'application (T2).
 *
 * <p><strong>Pourquoi un seul utilitaire.</strong> Les dix régions du Cameroun
 * portent un nom officiel dans chaque langue, et le serveur les renvoie DÉJÀ :
 * `AdministrativeAreaDto` porte `localizedNames`, et
 * `V4__seed_cameroon_administrative_structure.sql:14-23` les sème
 * (`{"fr": "Extrême-Nord", "en": "Far North"}`). Le mobile, lui, ne lisait ce
 * champ nulle part — il affichait `name`, donc le français, alors que l'anglais
 * lui arrivait dans la même réponse.</p>
 *
 * <p>Aucune clé de dictionnaire pour les régions : les dupliquer figerait dix
 * noms dans deux fichiers de plus et ferait diverger le mobile du serveur.</p>
 *
 * <p><strong>Les villes ne se traduisent pas</strong> (arbitrage T0 n°5), et
 * elles n'ont pas de `localizedNames` : `name` est alors rendu tel quel, avec
 * ses accents. La même fonction sert donc les deux cas sans condition.</p>
 */

/** La forme minimale d'une zone : ce dont cette fonction a besoin, et rien de plus. */
export interface NamedArea {
  name: string;
  localizedNames?: Record<string, string> | null;
}

export function areaName(
  area: NamedArea | null | undefined,
  language: AppLanguage,
): string {
  if (!area) return '';
  const localized = area.localizedNames?.[language];
  /*
   * Une chaîne vide dans la carte ne vaut pas mieux qu'une absence : on retombe
   * alors sur `name`, qui existe toujours.
   */
  return typeof localized === 'string' && localized.trim() !== '' ? localized : area.name;
}
