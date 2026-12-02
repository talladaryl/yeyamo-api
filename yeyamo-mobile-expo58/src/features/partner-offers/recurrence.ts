import { OFFER_LIMITS, type Weekday } from './partner-offers.types';

/** L'ordre des jours, du lundi au dimanche, pour l'affichage et le calcul. */
export const WEEKDAYS: readonly { key: Weekday; label: string; index: number }[] = [
  { key: 'MON', label: 'Lun', index: 1 },
  { key: 'TUE', label: 'Mar', index: 2 },
  { key: 'WED', label: 'Mer', index: 3 },
  { key: 'THU', label: 'Jeu', index: 4 },
  { key: 'FRI', label: 'Ven', index: 5 },
  { key: 'SAT', label: 'Sam', index: 6 },
  { key: 'SUN', label: 'Dim', index: 0 },
];

/** Les intervalles proposés pour un service de table, en minutes. */
export const SERVICE_INTERVALS = [15, 30, 60] as const;

/**
 * Les heures de début d'un service, d'une ouverture à une fermeture.
 *
 * <p>Le serveur n'a aucune notion de « service » : il ne connaît que des heures de
 * début. C'est donc ici que « de 19 h à 21 h 30, toutes les 30 minutes » devient
 * `['19:00', '19:30', '20:00', '20:30', '21:00', '21:30']`.</p>
 *
 * <p>L'heure de fermeture est **incluse** : une table qui s'assoit à l'heure de
 * fermeture du service est une table servie.</p>
 */
export function serviceStartTimes(open: string, close: string, intervalMinutes: number): string[] {
  const start = minutesOf(open);
  const end = minutesOf(close);
  if (start === null || end === null || end < start || intervalMinutes < 1) return [];
  const times: string[] = [];
  for (let minute = start; minute <= end; minute += intervalMinutes) {
    times.push(formatMinutes(minute));
    if (times.length > 96) break; // Une journée de quart d'heures : au-delà, la saisie est fausse.
  }
  return times;
}

/**
 * Combien de créneaux une répétition produirait.
 *
 * <p>Sert l'aperçu « 48 créneaux seront créés ». Le compte réel que rend le serveur
 * peut être plus bas : il ignore les occurrences déjà passées et celles qui existent
 * déjà (`created` et `skipped`).</p>
 */
export function countOccurrences(
  weekdays: readonly Weekday[],
  startTimes: readonly string[],
  fromDate: string,
  untilDate: string,
): number {
  const from = parseDate(fromDate);
  const until = parseDate(untilDate);
  if (!from || !until || until < from || weekdays.length === 0 || startTimes.length === 0) return 0;
  const wanted = new Set(
    weekdays.map((day) => WEEKDAYS.find((entry) => entry.key === day)?.index).filter((index) => index !== undefined),
  );
  let days = 0;
  for (const date = new Date(from); date <= until; date.setUTCDate(date.getUTCDate() + 1)) {
    if (wanted.has(date.getUTCDay())) days += 1;
  }
  return days * startTimes.length;
}

/** Le nombre de jours de la période, bornes comprises. */
export function periodLengthDays(fromDate: string, untilDate: string): number {
  const from = parseDate(fromDate);
  const until = parseDate(untilDate);
  if (!from || !until) return 0;
  return Math.round((until.getTime() - from.getTime()) / 86_400_000);
}

/** Vrai si la période tient dans les douze semaines que le serveur accepte. */
export function periodWithinLimit(fromDate: string, untilDate: string): boolean {
  const days = periodLengthDays(fromDate, untilDate);
  return days >= 0 && days <= OFFER_LIMITS.recurrenceMaxDays;
}

function minutesOf(time: string): number | null {
  const match = /^([01]\d|2[0-3]):([0-5]\d)$/.exec(time.trim());
  if (!match) return null;
  return Number(match[1]) * 60 + Number(match[2]);
}

function formatMinutes(total: number): string {
  const hours = Math.floor(total / 60) % 24;
  const minutes = total % 60;
  return `${String(hours).padStart(2, '0')}:${String(minutes).padStart(2, '0')}`;
}

function parseDate(value: string): Date | null {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value.trim());
  if (!match) return null;
  return new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])));
}

/**
 * Les repères du calcul, vérifiés au chargement du module en développement.
 *
 * <p>Même raison que pour `deposit.ts` : ce dépôt n'a pas d'outillage de test, et P5
 * n'autorise aucune dépendance nouvelle.</p>
 */
if (__DEV__) {
  const service = serviceStartTimes('19:00', '21:30', 30);
  if (service.length !== 6 || service[0] !== '19:00' || service[5] !== '21:30') {
    console.warn(`[recurrence] serviceStartTimes(19:00, 21:30, 30) vaut ${service.join(',')}`);
  }
  // Quatre samedis de suite, une heure de début : quatre créneaux.
  const saturdays = countOccurrences(['SAT'], ['10:00'], '2026-12-01', '2026-12-28');
  if (saturdays !== 4) {
    console.warn(`[recurrence] countOccurrences(4 samedis) vaut ${saturdays}, attendu 4`);
  }
  // Cinq jours, cinq heures, deux semaines : cinquante créneaux.
  const dinners = countOccurrences(
    ['TUE', 'WED', 'THU', 'FRI', 'SAT'],
    ['19:00', '19:30', '20:00', '20:30', '21:00'],
    '2026-12-01',
    '2026-12-14',
  );
  if (dinners !== 50) {
    console.warn(`[recurrence] countOccurrences(2 semaines de service) vaut ${dinners}, attendu 50`);
  }
  if (periodWithinLimit('2026-12-01', '2027-02-23')) {
    console.warn('[recurrence] 84 jours est la limite : 85 doit etre refuse');
  }
}
