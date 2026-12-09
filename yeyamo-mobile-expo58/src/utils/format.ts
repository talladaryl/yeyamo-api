import { formatRelativeDuration } from './datetime';

/**
 * Compact number formatting: 1234 → "1.2K", 1_200_000 → "1.2M"
 */
export function formatCount(n: number): string {
  if (n >= 1_000_000) return `${(n / 1_000_000).toFixed(1)}M`;
  if (n >= 1_000) return `${(n / 1_000).toFixed(1)}K`;
  return String(n);
}

/**
 * Duree relative, traduite (C4 T5.2).
 *
 * <p>Cette fonction rendait « just now », « 2m ago », « 1d ago » : des libelles
 * ANGLAIS figes, affiches sous une interface francaise. Elle delegue desormais a
 * {@link formatRelativeDuration}, qui passe par les traductions.</p>
 *
 * <p>Conservee comme nom, et non supprimee : trois ecrans l'appellent, et les
 * faire tous pointer vers la meme implementation est precisement ce qu'on
 * cherche -- une seule fonction de formatage partagee.</p>
 */
export function timeAgo(isoDate: string): string {
  return formatRelativeDuration(isoDate);
}

const deviceLocale = Intl.DateTimeFormat().resolvedOptions().locale || 'fr';

export function formatMoney(amount: string | number | null | undefined, currencyCode: string | null | undefined, locale = deviceLocale): string {
  if (amount === null || amount === undefined || amount === '') return '—';
  const value = typeof amount === 'number' ? amount : Number(amount);
  if (!Number.isFinite(value) || !currencyCode) return '—';
  return new Intl.NumberFormat(locale, { style: 'currency', currency: currencyCode, maximumFractionDigits: 2 }).format(value);
}

export function formatPhone(phone: string, countryCallingCode?: string | null): string {
  const trimmed = phone.trim();
  if (!trimmed || trimmed.startsWith('+') || !countryCallingCode) return trimmed;
  return `${countryCallingCode} ${trimmed.replace(/^0+/, '')}`;
}

export function formatDate(date: string | Date, timezone?: string | null, locale = deviceLocale): string {
  const value = typeof date === 'string' ? new Date(date) : date;
  if (Number.isNaN(value.getTime())) return '—';
  return new Intl.DateTimeFormat(locale, { dateStyle: 'medium', timeZone: timezone ?? undefined }).format(value);
}

/**
 * Truncate text with ellipsis
 */
export function truncate(text: string, maxLength: number): string {
  return text.length <= maxLength ? text : `${text.slice(0, maxLength - 1)}…`;
}
