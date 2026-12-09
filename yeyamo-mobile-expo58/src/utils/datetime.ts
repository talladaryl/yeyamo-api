import { getCurrentLanguage, i18n } from '@/i18n';

/**
 * Le formatage des dates du serveur, en un seul endroit (C4 T5).
 *
 * <p><strong>Pourquoi un module a part.</strong> Une page affichait
 * « 2026-12-08T20:54:04.075442Z » telle quelle, et la messagerie melangeait des
 * libelles anglais figes (« 1d ago ») avec une interface en francais. Les deux
 * defauts ont la meme cause : il n'existait aucune fonction partagee, donc chaque
 * ecran improvisait -- ou n'improvisait rien.</p>
 *
 * <p><strong>Le fuseau est celui du telephone</strong> : aucun appel ne passe de
 * `timeZone`, donc `Intl` emploie celui de l'appareil. C'est ce qu'il faut : un
 * message envoye a 20:54 heure de Douala doit se lire 20:54 a Douala.</p>
 */

/** Les fractions de seconde que le serveur peut ecrire, et ce qu'on en garde. */
const FRACTION = /(\.\d+)/;

/**
 * La date d'un instant ISO du serveur, ou `null`.
 *
 * <p><strong>Les fractions de seconde sont tronquees a trois chiffres.</strong>
 * Un `Instant` Java en ecrit six (`…04.075442Z`) et jusqu'a neuf. La norme ne
 * garantit que trois, et selon le moteur JavaScript le reste est ignore,
 * arrondi, ou rend la date invalide. Tronquer ici rend le resultat identique
 * partout -- et la precision perdue est de l'ordre de la microseconde, ce
 * qu'aucun affichage ne montre.</p>
 *
 * <p>Jamais d'exception : une valeur absente ou illisible rend `null`, et
 * l'appelant affiche alors une chaine vide. Montrer une date fausse serait pire
 * que ne rien montrer.</p>
 */
export function parseServerDate(value: string | Date | null | undefined): Date | null {
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? null : value;
  if (typeof value !== 'string' || !value.trim()) return null;
  const truncated = value.replace(FRACTION, (fraction) => fraction.slice(0, 4));
  const parsed = new Date(truncated);
  return Number.isNaN(parsed.getTime()) ? null : parsed;
}

/** Le jour LOCAL d'un instant, sous une forme comparable. */
function localDayKey(date: Date): string {
  return `${date.getFullYear()}-${date.getMonth()}-${date.getDate()}`;
}

/** Deux instants tombent-ils le meme jour, dans le fuseau du telephone ? */
export function isSameLocalDay(
  left: string | Date | null | undefined,
  right: string | Date | null | undefined,
): boolean {
  const a = parseServerDate(left);
  const b = parseServerDate(right);
  if (!a || !b) return false;
  return localDayKey(a) === localDayKey(b);
}

/** Le nombre de jours LOCAUX entre deux instants : 0 aujourd'hui, 1 hier. */
function localDaysBefore(date: Date, reference: Date): number {
  const start = new Date(reference.getFullYear(), reference.getMonth(), reference.getDate());
  const day = new Date(date.getFullYear(), date.getMonth(), date.getDate());
  return Math.round((start.getTime() - day.getTime()) / 86_400_000);
}

function locale(): string {
  return getCurrentLanguage() === 'en' ? 'en' : 'fr';
}

/** « 20:54 », dans le fuseau du telephone. */
function timeOf(date: Date): string {
  return new Intl.DateTimeFormat(locale(), { hour: '2-digit', minute: '2-digit' }).format(date);
}

/** « 8 déc. », ou « 8 déc. 2025 » quand ce n'est pas l'annee courante. */
function shortDateOf(date: Date, reference: Date): string {
  const sameYear = date.getFullYear() === reference.getFullYear();
  return new Intl.DateTimeFormat(locale(), sameYear
    ? { day: 'numeric', month: 'short' }
    : { day: 'numeric', month: 'short', year: 'numeric' }).format(date);
}

function phrase(key: string, count: number): string {
  return i18n.t(`datetime.${key}`).replace('{n}', String(count));
}

/**
 * La date d'une publication, d'un commentaire ou d'un message.
 *
 * <p>« à l'instant », « il y a 5 min », « il y a 3 h », « hier à 20:54 »,
 * « 8 déc. ». Chaine VIDE si la date est illisible -- jamais la chaine ISO
 * brute, qui est exactement ce que ce correctif retire de l'interface.</p>
 */
export function formatPostDate(
  value: string | Date | null | undefined,
  now: Date = new Date(),
): string {
  const date = parseServerDate(value);
  if (!date) return '';

  const seconds = Math.floor((now.getTime() - date.getTime()) / 1000);
  // Une date dans le futur -- horloge du telephone en retard sur le serveur --
  // se lit « à l'instant » plutot que « il y a -3 min ».
  if (seconds < 60) return i18n.t('datetime.now');

  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return phrase('minutes', minutes);

  const days = localDaysBefore(date, now);
  if (days === 0) return phrase('hours', Math.floor(minutes / 60));
  if (days === 1) return i18n.t('datetime.yesterdayAt').replace('{time}', timeOf(date));
  return shortDateOf(date, now);
}

/**
 * Une duree relative courte, pour une liste de conversations.
 *
 * <p>Remplace l'ancien `timeAgo`, qui rendait « just now » et « 1d ago » en dur
 * -- de l'anglais sous une interface francaise. Les libelles passent maintenant
 * par les traductions.</p>
 */
export function formatRelativeDuration(
  value: string | Date | null | undefined,
  now: Date = new Date(),
): string {
  const date = parseServerDate(value);
  if (!date) return '';

  const seconds = Math.floor((now.getTime() - date.getTime()) / 1000);
  if (seconds < 60) return i18n.t('datetime.now');
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return phrase('minutes', minutes);
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return phrase('hours', hours);
  return phrase('days', Math.floor(hours / 24));
}

/**
 * L'en-tete d'un groupe de messages : « Aujourd'hui », « Hier », ou la date.
 *
 * <p>Calcule sur le jour LOCAL du message, et non sur un libelle fixe. Le defaut
 * corrige : la conversation affichait un seul en-tete « Aujourd'hui » en tete de
 * liste, quels que soient les jours des messages -- ceux de la veille s'y
 * trouvaient donc rangés sous « Aujourd'hui ».</p>
 */
export function formatDayHeader(
  value: string | Date | null | undefined,
  now: Date = new Date(),
): string {
  const date = parseServerDate(value);
  if (!date) return '';
  const days = localDaysBefore(date, now);
  if (days === 0) return i18n.t('datetime.today');
  if (days === 1) return i18n.t('datetime.yesterday');
  return new Intl.DateTimeFormat(locale(), date.getFullYear() === now.getFullYear()
    ? { weekday: 'long', day: 'numeric', month: 'long' }
    : { day: 'numeric', month: 'long', year: 'numeric' }).format(date);
}
