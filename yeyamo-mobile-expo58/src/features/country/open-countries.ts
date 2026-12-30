/**
 * Les pays OUVERTS en V1 (F4.1).
 *
 * <p><strong>Une seule configuration, et rien de supprimé.</strong> V1 n'ouvre
 * que le Cameroun. Partout où l'on choisit un pays — inscription, profil,
 * création d'un lieu, d'un événement, d'une offre, suggestion, filtres
 * d'Explorer — il est la seule option proposée, et il est présélectionné.</p>
 *
 * <p>Le code des autres pays n'est pas retiré : les écrans, les requêtes et les
 * types continuent de savoir traiter une liste à plusieurs entrées. Seule cette
 * liste décide de ce qui est visible, et il suffit d'y ajouter un code pour
 * rouvrir un pays. C'est ce que demande F4.1 : masquer par configuration, pas
 * par suppression.</p>
 *
 * <p>Le serveur garde ses contrôles : il refuse déjà un pays qu'il ne sert pas.
 * Ce filtre est une décision d'affichage, jamais une garantie de sécurité.</p>
 */
export const OPEN_COUNTRY_CODES: readonly string[] = ['CM'];

/** Le pays présélectionné : le premier ouvert. */
export const DEFAULT_COUNTRY_CODE = OPEN_COUNTRY_CODES[0];

/** Vrai quand ce code est ouvert en V1. La casse n'a pas d'importance. */
export function isOpenCountry(code: string | null | undefined): boolean {
  if (!code) return false;
  return OPEN_COUNTRY_CODES.includes(String(code).trim().toUpperCase());
}

/**
 * La liste, réduite aux pays ouverts.
 *
 * <p>Une liste vide en entrée reste vide : le filtre ne fabrique jamais un pays
 * que le serveur n'a pas rendu. Un pays ouvert mais absent de la réponse n'est
 * donc pas proposé — c'est le serveur qui dit ce qui existe, cette liste dit
 * seulement ce qui est montré.</p>
 */
export function openCountriesOnly<T extends { code: string }>(countries: readonly T[]): T[] {
  return countries.filter((country) => isOpenCountry(country.code));
}

/**
 * Le code à présélectionner, parmi ce que le serveur a rendu.
 *
 * @returns le pays déjà choisi s'il est ouvert, sinon le pays ouvert par défaut
 *     quand il est disponible, sinon `null` — jamais un code que le serveur
 *     n'aurait pas rendu.
 */
export function preselectedCountryCode<T extends { code: string }>(
    countries: readonly T[], current?: string | null): string | null {
  if (isOpenCountry(current)) return String(current).trim().toUpperCase();
  const open = openCountriesOnly(countries);
  const preferred = open.find((country) => country.code.toUpperCase() === DEFAULT_COUNTRY_CODE);
  return (preferred ?? open[0])?.code.toUpperCase() ?? null;
}
