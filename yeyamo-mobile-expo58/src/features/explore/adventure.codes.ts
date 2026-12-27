/**
 * Tous les codes du planificateur d'aventure, en français (P3 c).
 *
 * <p><strong>Ce qu'on voyait à l'écran.</strong> « NO_COMPATIBLE_CANDIDATES » et
 * « UNKNOWN_PRICE_EXCLUDED_BY_STRICT_BUDGET », tels quels, en liste à puces sous
 * un titre « À noter ». `adventure-plan.tsx` imprimait `warnings.map((warning) =>
 * • {warning})` et `noResultsReason` sans la moindre traduction : TOUT code
 * renvoyé par recommendation-service s'affichait brut.</p>
 *
 * <p><strong>Pourquoi un inventaire, et pas trois traductions.</strong> Corriger
 * les deux codes vus sur la capture laisserait les cinq autres apparaître au
 * premier cas de figure un peu différent. Ce module couvre les codes que le
 * planificateur peut produire — avertissements, raison d'absence, motifs de
 * recommandation, erreurs de validation — et tout code inconnu retombe sur une
 * phrase générique. Un code technique ne peut donc plus atteindre l'écran, même
 * si le serveur en ajoute un demain.</p>
 *
 * <p>Les codes sont relevés dans `AdventurePlanService` et `ApiExceptionHandler`
 * de recommendation-service ; le harnais vérifie que l'inventaire les couvre
 * tous.</p>
 */

/** Ce qu'on dit quand le code n'est pas connu de cette version de l'application. */
export const ADVENTURE_GENERIC_NOTE = 'Une information de ce planning n’a pas pu être détaillée.';

/**
 * Les avertissements : ce que le planning signale sans empêcher quoi que ce soit.
 */
const WARNINGS: Record<string, string> = {
  // P3 b : il ne dit plus « exclu », parce que plus rien n'est exclu pour cela.
  UNKNOWN_PRICE_INCLUDED: 'Certains lieux n’affichent pas de prix.',
  // L'ancien code, encore possible tant qu'un service non reconstruit tourne.
  UNKNOWN_PRICE_EXCLUDED_BY_STRICT_BUDGET: 'Certains lieux n’affichent pas de prix.',
  OPENING_HOURS_UNKNOWN: 'Les horaires de certains lieux ne sont pas connus : vérifiez avant de vous déplacer.',
};

/**
 * Les raisons d'absence : ce qui explique un planning vide.
 */
const NO_RESULTS: Record<string, string> = {
  NO_COMPATIBLE_CANDIDATES: 'Aucun lieu ne correspond encore à vos critères pour ces dates.',
  NO_COMPATIBLE_REPLACEMENT: 'Aucune autre proposition compatible n’est disponible pour le moment.',
};

/**
 * Les motifs d'une proposition : pourquoi ce lieu figure dans le planning.
 */
const REASONS: Record<string, string> = {
  COUNTRY_MATCH: 'Dans votre pays',
  INTEREST_MATCH: 'Correspond à vos centres d’intérêt',
  EVENT_TIME_WINDOW_MATCH: 'Se tient pendant vos dates',
};

/**
 * Les refus de la validation, tels que `ApiExceptionHandler` les renvoie.
 */
const ERRORS: Record<string, string> = {
  INVALID_REQUEST: 'Les critères de cette aventure sont incomplets.',
  INVALID_DATE_RANGE: 'La date de fin doit suivre la date de début.',
  DATE_RANGE_TOO_LARGE: 'Une aventure ne peut pas dépasser la durée autorisée.',
  INVALID_TIME_RANGE: 'L’heure de fin doit suivre l’heure de début.',
  COUNTRY_NOT_AVAILABLE: 'Yeyamo n’est pas encore ouvert dans ce pays.',
  INVALID_BUDGET: 'Le budget indiqué n’est pas valide.',
  INVALID_CURRENCY: 'Cette devise n’est pas prise en charge.',
  ADVENTURE_PLAN_NOT_FOUND: 'Ce planning est introuvable ou vous n’y avez plus accès.',
  // AP 2.1 b : le serveur distingue désormais « introuvable » de « pas à vous ».
  ADVENTURE_PLAN_FORBIDDEN: 'Ce planning ne vous appartient pas.',
  RECOMMENDATIONS_UNAVAILABLE: 'Les aventures sont momentanément indisponibles.',
};

const ALL: Record<string, string> = { ...WARNINGS, ...NO_RESULTS, ...REASONS, ...ERRORS };

function labelOf(table: Record<string, string>, code: string | null | undefined): string {
  const key = typeof code === 'string' ? code.trim().toUpperCase() : '';
  return table[key] ?? ADVENTURE_GENERIC_NOTE;
}

export function adventureWarningLabel(code: string | null | undefined): string {
  return labelOf(WARNINGS, code);
}

export function adventureNoResultsLabel(code: string | null | undefined): string {
  return labelOf(NO_RESULTS, code);
}

export function adventureReasonLabel(code: string | null | undefined): string {
  return labelOf(REASONS, code);
}

export function adventureErrorLabel(code: string | null | undefined): string {
  return labelOf(ERRORS, code);
}

/** N'importe quel code du planificateur, quelle que soit sa famille. */
export function adventureCodeLabel(code: string | null | undefined): string {
  return labelOf(ALL, code);
}

/** Les codes couverts : sert au harnais, pour qu'aucun n'échappe à l'inventaire. */
export const KNOWN_ADVENTURE_CODES = Object.keys(ALL);

/**
 * L'heure telle qu'on la lit, sans les secondes (P3 d).
 *
 * <p>Le serveur sérialise une `LocalTime` en « 09:00:00 ». L'écran l'affichait
 * tel quel : « 09:00:00 à 17:00:00 ». Personne n'écrit l'heure comme ça.</p>
 */
export function adventureTimeLabel(value: string | null | undefined): string | null {
  if (typeof value !== 'string') return null;
  const match = /^(\d{1,2}):(\d{2})/.exec(value.trim());
  if (!match) return null;
  return `${match[1].padStart(2, '0')}:${match[2]}`;
}
