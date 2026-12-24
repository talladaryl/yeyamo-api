/**
 * Quand le contrôle est-il possible ? (T2-C 6.2 et 6.3)
 *
 * <p>Les marges sont celles du serveur, qui les applique seul — `validFrom` et
 * `validUntil` sont calculés par `StaffInvitationService.windowFor` depuis les
 * dates de l'événement. L'application les recalcule ici UNIQUEMENT pour écrire
 * le bon message : elle n'autorise rien, le scan est refusé côté serveur par
 * `ScanService.isStaffAuthorized`, qui compare `validFrom`/`validUntil` à
 * l'instant courant.</p>
 *
 * <p>Les deux valeurs doivent rester identiques à celles de
 * `StaffInvitationService` : 3 heures avant le début, 6 heures après la fin. Un
 * test le vérifie des deux côtés.</p>
 */
export const DOORS_OPEN_BEFORE_START_HOURS = 3;
export const GRACE_AFTER_END_HOURS = 6;

const HOUR_MS = 3_600_000;

export type StaffWindowState = 'before' | 'open' | 'over' | 'unknown';

/**
 * L'état de la fenêtre pour un événement, à l'instant donné.
 *
 * <p>`unknown` quand l'événement n'a pas de dates : le serveur reste seul juge,
 * et l'écran n'affirme alors rien.</p>
 */
export function staffWindowState(
  event: { startAt: string | null; endAt: string | null },
  now: number = Date.now(),
): StaffWindowState {
  const start = event.startAt ? new Date(event.startAt).getTime() : Number.NaN;
  const end = event.endAt ? new Date(event.endAt).getTime() : Number.NaN;
  if (!Number.isFinite(start) || !Number.isFinite(end)) return 'unknown';
  if (now < start - DOORS_OPEN_BEFORE_START_HOURS * HOUR_MS) return 'before';
  if (now > end + GRACE_AFTER_END_HOURS * HOUR_MS) return 'over';
  return 'open';
}

/** L'instant où le contrôle s'ouvre, en ISO, ou `null` sans date de début. */
export function staffWindowOpensAt(event: { startAt: string | null }): string | null {
  if (!event.startAt) return null;
  const start = new Date(event.startAt).getTime();
  if (!Number.isFinite(start)) return null;
  return new Date(start - DOORS_OPEN_BEFORE_START_HOURS * HOUR_MS).toISOString();
}
