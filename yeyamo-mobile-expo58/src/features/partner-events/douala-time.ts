/**
 * Les dates d'un événement se saisissent et s'affichent à l'heure de Douala.
 *
 * <p>Le serveur ne connaît que des instants UTC (`Instant` en Java, ISO-8601 avec
 * `Z`). L'affichage, lui, doit être celui du lieu : un concert annoncé à 19 h 00 est
 * à 19 h 00 à Douala, que le téléphone soit réglé sur Paris ou sur Montréal.</p>
 *
 * <p>`Africa/Douala` est à UTC+1 toute l'année, sans heure d'été : un décalage fixe
 * suffit, et évite de dépendre du fuseau du téléphone ou d'`Intl`, dont le jeu de
 * fuseaux n'est pas garanti sur toutes les versions de Hermes.</p>
 */
const DOUALA_OFFSET_HOURS = 1;
const HOUR_MS = 3_600_000;

/** Les jours et mois en français, pour ne dépendre d'aucune locale du système. */
const DAYS = ['dim.', 'lun.', 'mar.', 'mer.', 'jeu.', 'ven.', 'sam.'];
const MONTHS = ['janv.', 'févr.', 'mars', 'avr.', 'mai', 'juin',
  'juil.', 'août', 'sept.', 'oct.', 'nov.', 'déc.'];

/** L'instant vu de Douala, pour en lire les composantes avec les méthodes UTC. */
function atDouala(iso: string): Date | null {
  const parsed = new Date(iso);
  if (Number.isNaN(parsed.getTime())) return null;
  return new Date(parsed.getTime() + DOUALA_OFFSET_HOURS * HOUR_MS);
}

/** « sam. 15 janv. · 19 h 00 ». */
export function formatDoualaDateTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  const date = atDouala(iso);
  if (!date) return '—';
  return `${DAYS[date.getUTCDay()]} ${date.getUTCDate()} ${MONTHS[date.getUTCMonth()]} · ${time(date)}`;
}

/** « 19 h 00 ». */
export function formatDoualaTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  const date = atDouala(iso);
  return date ? time(date) : '—';
}

/** « 15 janvier 2026 », pour un en-tête de détail. */
export function formatDoualaDay(iso: string | null | undefined): string {
  if (!iso) return '—';
  const date = atDouala(iso);
  if (!date) return '—';
  return `${DAYS[date.getUTCDay()]} ${date.getUTCDate()} ${MONTHS[date.getUTCMonth()]} ${date.getUTCFullYear()}`;
}

function time(date: Date): string {
  const minutes = String(date.getUTCMinutes()).padStart(2, '0');
  return `${date.getUTCHours()} h ${minutes}`;
}

/** La date du jour à Douala, au format `AAAA-MM-JJ` attendu par `DateTimeField`. */
export function doualaDatePart(iso: string | null | undefined): string {
  const date = iso ? atDouala(iso) : atDouala(new Date().toISOString());
  if (!date) return '';
  return `${date.getUTCFullYear()}-${String(date.getUTCMonth() + 1).padStart(2, '0')}-${String(date.getUTCDate()).padStart(2, '0')}`;
}

/** L'heure à Douala, au format `HH:MM` attendu par `DateTimeField`. */
export function doualaTimePart(iso: string | null | undefined): string {
  const date = iso ? atDouala(iso) : atDouala(new Date().toISOString());
  if (!date) return '';
  return `${String(date.getUTCHours()).padStart(2, '0')}:${String(date.getUTCMinutes()).padStart(2, '0')}`;
}

/**
 * L'instant UTC correspondant à une date et une heure lues à Douala.
 *
 * @returns `null` si la saisie est incomplète ou illisible : l'appelant garde alors
 *     son bouton « Continuer » inactif plutôt que d'envoyer une date fausse.
 */
export function doualaToIso(datePart: string, timePart: string): string | null {
  const dateMatch = /^(\d{4})-(\d{2})-(\d{2})$/.exec(datePart.trim());
  const timeMatch = /^(\d{1,2}):(\d{2})$/.exec(timePart.trim());
  if (!dateMatch || !timeMatch) return null;
  const [, year, month, day] = dateMatch;
  const [, hours, minutes] = timeMatch;
  const utc = Date.UTC(Number(year), Number(month) - 1, Number(day), Number(hours), Number(minutes));
  if (Number.isNaN(utc)) return null;
  return new Date(utc - DOUALA_OFFSET_HOURS * HOUR_MS).toISOString();
}

/** Trois heures après le début : la fin proposée par défaut. */
export function defaultEndFrom(startIso: string): string {
  return new Date(new Date(startIso).getTime() + 3 * HOUR_MS).toISOString();
}

/** Le prix en entiers, comme XAF l'exige : « 2 500 FCFA », ou « Gratuit ». */
export function formatPrice(price: number): string {
  if (!price) return 'Gratuit';
  return `${Math.round(price).toLocaleString('fr-FR')} FCFA`;
}
