import { currentLanguage } from './language.store';
import type { AppLanguage } from './language.mapping';

/**
 * Les formats de date, d'heure et de montant, sans `Intl` (T1).
 *
 * <p><strong>Pourquoi sans `Intl`.</strong> Le moteur est Hermes
 * (`jsEngine` n'est pingle nulle part, donc le defaut d'Expo SDK 58), sans
 * polyfill, et son `Intl` est partiel : `notation: 'compact'`, employe cinq
 * fois dans l'application, en est la partie la plus fragile. Plutot que de
 * parier sur le moteur, ces fonctions n'emploient que des tables : deux langues
 * et un fuseau, cela tient en quelques dizaines de lignes, et cela se verifie
 * sous Node dans le harnais existant.</p>
 *
 * <p><strong>Le fuseau.</strong> Africa/Douala, soit UTC+1 toute l'annee : le
 * Cameroun n'observe pas l'heure d'ete, donc un decalage fixe est EXACT, pas
 * une approximation. C'est la meme hypothese que `douala-time.ts`.</p>
 *
 * <p>T1 pose ce module et ses tests. Le remplacement des 56 points de
 * formatage encore figes en `'fr-FR'` se fait en T2 et T3, au fil des ecrans.</p>
 */

/** Le decalage de Douala, en millisecondes. Aucune heure d'ete au Cameroun. */
const DOUALA_OFFSET_MS = 1 * 60 * 60 * 1000;

const MONTHS_SHORT: Record<AppLanguage, readonly string[]> = {
  fr: ['janv.', 'févr.', 'mars', 'avr.', 'mai', 'juin', 'juil.', 'août', 'sept.', 'oct.', 'nov.', 'déc.'],
  en: ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'],
};

const MONTHS_LONG: Record<AppLanguage, readonly string[]> = {
  fr: ['janvier', 'février', 'mars', 'avril', 'mai', 'juin', 'juillet', 'août', 'septembre', 'octobre', 'novembre', 'décembre'],
  en: ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'],
};

/** Dimanche en tete : c'est l'ordre de `Date.prototype.getUTCDay`. */
const DAYS_SHORT: Record<AppLanguage, readonly string[]> = {
  fr: ['dim.', 'lun.', 'mar.', 'mer.', 'jeu.', 'ven.', 'sam.'],
  en: ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'],
};

/** « à » en francais, « at » en anglais : le mot qui relie la date et l'heure. */
const AT: Record<AppLanguage, string> = { fr: 'à', en: 'at' };

/** Le separateur des milliers : espace insecable etroite en francais, virgule en anglais. */
const THOUSANDS: Record<AppLanguage, string> = { fr: '\u202f', en: ',' };

/** Le separateur decimal. */
const DECIMAL: Record<AppLanguage, string> = { fr: ',', en: '.' };

/** Le suffixe du millier abrege : « 1,2 k » en francais, « 1.2k » en anglais. */
const THOUSAND_SUFFIX: Record<AppLanguage, string> = { fr: '\u00a0k', en: 'k' };
const MILLION_SUFFIX: Record<AppLanguage, string> = { fr: '\u00a0M', en: 'M' };

function lang(explicit?: AppLanguage): AppLanguage {
  return explicit ?? currentLanguage();
}

/**
 * Les parties d'un instant, lues a l'heure de Douala.
 *
 * <p>On deplace l'instant du decalage puis on lit les composantes UTC : c'est
 * la seule facon d'etre independant du fuseau de l'APPAREIL, qui n'est pas
 * forcement celui du Cameroun.</p>
 */
function doualaParts(value: Date | string | number) {
  const date = value instanceof Date ? value : new Date(value);
  if (Number.isNaN(date.getTime())) return null;
  const shifted = new Date(date.getTime() + DOUALA_OFFSET_MS);
  return {
    year: shifted.getUTCFullYear(),
    month: shifted.getUTCMonth(),
    day: shifted.getUTCDate(),
    weekday: shifted.getUTCDay(),
    hours: shifted.getUTCHours(),
    minutes: shifted.getUTCMinutes(),
  };
}

function two(value: number): string {
  return value < 10 ? `0${value}` : String(value);
}

/** « 10:00 », dans les deux langues : l'heure se lit sur 24 heures au Cameroun. */
export function formatTime(value: Date | string | number, language?: AppLanguage): string {
  const parts = doualaParts(value);
  if (!parts) return '';
  void lang(language);
  return `${two(parts.hours)}:${two(parts.minutes)}`;
}

/** « sam. 2 janv. 2027 » et « Sat, Jan 2, 2027 ». */
export function formatDate(value: Date | string | number, language?: AppLanguage): string {
  const parts = doualaParts(value);
  if (!parts) return '';
  const l = lang(language);
  const weekday = DAYS_SHORT[l][parts.weekday];
  const month = MONTHS_SHORT[l][parts.month];
  return l === 'fr'
    ? `${weekday} ${parts.day} ${month} ${parts.year}`
    : `${weekday}, ${month} ${parts.day}, ${parts.year}`;
}

/** « sam. 2 janv. 2027 à 10:00 » et « Sat, Jan 2, 2027 at 10:00 ». */
export function formatDateTime(value: Date | string | number, language?: AppLanguage): string {
  const parts = doualaParts(value);
  if (!parts) return '';
  const l = lang(language);
  return `${formatDate(value, l)} ${AT[l]} ${formatTime(value, l)}`;
}

/** « 2 janvier 2027 » et « January 2, 2027 », pour un titre. */
export function formatDateLong(value: Date | string | number, language?: AppLanguage): string {
  const parts = doualaParts(value);
  if (!parts) return '';
  const l = lang(language);
  const month = MONTHS_LONG[l][parts.month];
  return l === 'fr' ? `${parts.day} ${month} ${parts.year}` : `${month} ${parts.day}, ${parts.year}`;
}

/**
 * Un entier groupe par milliers : « 7 500 » et « 7,500 ».
 *
 * <p>Le groupement est fait a la main, chiffre par chiffre, sans
 * `toLocaleString` : c'est lui qui depend d'`Intl`.</p>
 */
export function formatNumber(value: number, language?: AppLanguage): string {
  if (!Number.isFinite(value)) return '';
  const l = lang(language);
  const negative = value < 0;
  const digits = String(Math.trunc(Math.abs(value)));
  let grouped = '';
  for (let index = 0; index < digits.length; index += 1) {
    const fromEnd = digits.length - index;
    grouped += digits[index];
    if (fromEnd > 1 && (fromEnd - 1) % 3 === 0) grouped += THOUSANDS[l];
  }
  return negative ? `-${grouped}` : grouped;
}

/** « 7 500 FCFA » et « 7,500 FCFA ». FCFA ne se traduit pas. */
export function formatAmount(value: number | null | undefined, language?: AppLanguage): string {
  if (typeof value !== 'number' || !Number.isFinite(value)) return '—';
  return `${formatNumber(Math.round(value), language)} FCFA`;
}

/** « Gratuit » et « Free » quand le montant est nul. */
export function formatPrice(value: number | null | undefined, language?: AppLanguage): string {
  const l = lang(language);
  if (!value) return l === 'fr' ? 'Gratuit' : 'Free';
  return formatAmount(value, l);
}

/**
 * La forme compacte d'un compteur : « 1,2 k » et « 1.2k », « 3,4 M » et « 3.4M ».
 *
 * <p>C'est le remplacant de `notation: 'compact'`, l'option d'`Intl` la plus
 * fragile sous Hermes. En dessous de mille, le nombre est rendu tel quel : un
 * « 0,9 k » serait moins lisible que « 900 ».</p>
 */
export function formatCompact(value: number | null | undefined, language?: AppLanguage): string {
  if (typeof value !== 'number' || !Number.isFinite(value)) return '—';
  const l = lang(language);
  const absolute = Math.abs(value);
  if (absolute < 1_000) return formatNumber(value, l);

  const million = absolute >= 1_000_000;
  const scaled = absolute / (million ? 1_000_000 : 1_000);
  // Une decimale, et seulement si elle apporte quelque chose : « 2 k », pas « 2,0 k ».
  const rounded = Math.round(scaled * 10) / 10;
  const whole = Math.trunc(rounded);
  const tenth = Math.round((rounded - whole) * 10);
  const body = tenth === 0 ? String(whole) : `${whole}${DECIMAL[l]}${tenth}`;
  const suffix = million ? MILLION_SUFFIX[l] : THOUSAND_SUFFIX[l];
  return `${value < 0 ? '-' : ''}${body}${suffix}`;
}
