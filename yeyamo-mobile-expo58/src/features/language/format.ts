import { translateIn } from './translate';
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
  if (value == null) return null;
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

const DAYS_LONG: Record<AppLanguage, readonly string[]> = {
  fr: ['dimanche', 'lundi', 'mardi', 'mercredi', 'jeudi', 'vendredi', 'samedi'],
  en: ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'],
};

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

/*
 * ── Les dates CALENDAIRES ─────────────────────────────────────────────────
 *
 * Une date comme « 2027-01-02 » n'est pas un instant : c'est une case du
 * calendrier. Lui appliquer un fuseau serait FAUX -- c'est ce que faisait
 * `adventure-plan.tsx`, qui construisait `new Date(annee, mois, jour, 12)` a
 * midi precisement pour se premunir du decalage. Ces fonctions-ci lisent les
 * trois nombres et n'appliquent aucun decalage, donc le probleme n'existe pas.
 */

/** Les trois nombres d'une date `AAAA-MM-JJ`, ou nul si la forme ne colle pas. */
function calendarParts(iso: string): { year: number; month: number; day: number } | null {
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(String(iso));
  if (!m) return null;
  const month = Number(m[2]) - 1;
  if (month < 0 || month > 11) return null;
  return { year: Number(m[1]), month, day: Number(m[3]) };
}

/** « 2 janvier » et « January 2 », sans l'annee. */
export function formatCalendarDayMonth(iso: string, language?: AppLanguage): string {
  const parts = calendarParts(iso);
  if (!parts) return '';
  const l = lang(language);
  const month = MONTHS_LONG[l][parts.month];
  return l === 'fr' ? `${parts.day} ${month}` : `${month} ${parts.day}`;
}

/** « 2 janv. » et « Jan 2 », la forme courte d'une periode. */
export function formatCalendarDayMonthShort(iso: string, language?: AppLanguage): string {
  const parts = calendarParts(iso);
  if (!parts) return '';
  const l = lang(language);
  const month = MONTHS_SHORT[l][parts.month];
  return l === 'fr' ? `${parts.day} ${month}` : `${month} ${parts.day}`;
}

/**
 * « samedi 2 janvier » et « Saturday, January 2 ».
 *
 * <p>Le jour de la semaine est calcule depuis la date calendaire elle-meme, par
 * la congruence de Zeller : aucun objet `Date`, donc aucun fuseau en jeu.</p>
 */
export function formatCalendarWeekdayDayMonth(iso: string, language?: AppLanguage): string {
  const parts = calendarParts(iso);
  if (!parts) return '';
  const l = lang(language);
  const weekday = DAYS_LONG[l][calendarWeekday(parts.year, parts.month, parts.day)];
  const month = MONTHS_LONG[l][parts.month];
  return l === 'fr' ? `${weekday} ${parts.day} ${month}` : `${weekday}, ${month} ${parts.day}`;
}

/** Le jour de la semaine, 0 = dimanche, sans passer par `Date`. */
function calendarWeekday(year: number, month: number, day: number): number {
  // Congruence de Zeller, avec janvier et fevrier rattaches a l'annee precedente.
  const m = month + 1;
  const decaleM = m < 3 ? m + 12 : m;
  const decaleY = m < 3 ? year - 1 : year;
  const k = decaleY % 100;
  const j = Math.floor(decaleY / 100);
  const h = (day + Math.floor((13 * (decaleM + 1)) / 5) + k + Math.floor(k / 4)
    + Math.floor(j / 4) + 5 * j) % 7;
  // Zeller rend 0 = samedi ; on ramene sur 0 = dimanche.
  return (h + 6) % 7;
}

/** « 2 janvier 2027 » et « January 2, 2027 ». */
export function formatCalendarDate(iso: string, language?: AppLanguage): string {
  const parts = calendarParts(iso);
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

/**
 * Un nombre a decimales, avec le separateur de la langue : « 1,25 » et « 1.25 ».
 *
 * <p>T2b. Le lecteur audio de la culture ecrivait
 * `String(speed).replace('.', ',')` : une virgule imposee a l'anglais. La
 * substitution appartient ici, aupres des autres separateurs, et non dans un
 * composant.</p>
 */
export function formatDecimal(value: number | null | undefined, language?: AppLanguage): string {
  if (typeof value !== 'number' || !Number.isFinite(value)) return '—';
  return String(value).replace('.', DECIMAL[lang(language)]);
}

/*
 * ── Les INSTANTS abreges ──────────────────────────────────────────────────
 *
 * T2b. Les ecrans de (explore) construisaient eux-memes « 12 janv. 2027 » et
 * « 2-5 janv. » avec `toLocaleDateString('fr-FR', …)` : le francais y etait
 * fige, et sous Hermes le resultat depend de l'ICU embarque. Ces quatre
 * fonctions remplacent ces quatre points d'appel, dans l'heure de Douala comme
 * le reste du module.
 */

/** « 12 janv. » et « Jan 12 ». */
export function formatDayMonth(value: Date | string | number, language?: AppLanguage): string {
  const parts = doualaParts(value);
  if (!parts) return '';
  const l = lang(language);
  const month = MONTHS_SHORT[l][parts.month];
  return l === 'fr' ? `${parts.day} ${month}` : `${month} ${parts.day}`;
}

/** « 12 janv. 2027 » et « Jan 12, 2027 ». */
export function formatDayMonthYear(value: Date | string | number, language?: AppLanguage): string {
  const parts = doualaParts(value);
  if (!parts) return '';
  const l = lang(language);
  const month = MONTHS_SHORT[l][parts.month];
  return l === 'fr' ? `${parts.day} ${month} ${parts.year}` : `${month} ${parts.day}, ${parts.year}`;
}

/**
 * Le mois abrege SANS son point, pour une pastille de calendrier.
 *
 * <p>L'ancien code ecrivait `.replace('.', '')` apres coup ; le point
 * n'existe que dans l'abreviation francaise, donc il se retire ici.</p>
 */
export function formatMonthBadge(value: Date | string | number, language?: AppLanguage): string {
  const parts = doualaParts(value);
  if (!parts) return '';
  return MONTHS_SHORT[lang(language)][parts.month].replace('.', '');
}

/** Le jour sur deux chiffres : « 02 ». Le repli, quand la date est invalide, est « -- ». */
export function formatDayBadge(value: Date | string | number): string {
  const parts = doualaParts(value);
  return parts ? two(parts.day) : '--';
}

/**
 * Deux dates du meme mois : « 2-5 janv. » et « Jan 2-5 ».
 *
 * <p>Quand les mois different, les deux dates sont ecrites en entier.</p>
 */
export function formatDayRange(start: Date | string | number, end: Date | string | number, language?: AppLanguage): string {
  const a = doualaParts(start);
  const b = doualaParts(end);
  if (!a || !b) return '';
  const l = lang(language);
  if (a.month !== b.month) return `${formatDayMonth(start, l)} – ${formatDayMonth(end, l)}`;
  const month = MONTHS_SHORT[l][b.month];
  return l === 'fr' ? `${a.day}-${b.day} ${month}` : `${month} ${a.day}-${b.day}`;
}

/** Dates relatives pour les listes, avec repli sur la date à Douala. */
export function formatTimeAgo(value: string, language: AppLanguage, now = Date.now()): string {
  const seconds = (now - Date.parse(value)) / 1000;
  if (!Number.isFinite(seconds)) return '';
  if (seconds < 0) return formatDateTime(value, language);
  if (seconds < 60) return translateIn(language, 'datetime.now');
  if (seconds < 3600) return translateIn(language, 'datetime.minutesAgo', { value: Math.floor(seconds / 60) });
  if (seconds < 86400) return translateIn(language, 'datetime.hoursAgo', { value: Math.floor(seconds / 3600) });
  if (seconds < 604800) return translateIn(language, 'datetime.daysAgo', { count: Math.floor(seconds / 86400) });
  return formatDayMonth(value, language);
}
