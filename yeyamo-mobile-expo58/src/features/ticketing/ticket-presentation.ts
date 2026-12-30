/**
 * Ce qu'une carte de « Mes billets » doit dire (F3.1).
 *
 * <p><strong>Le constat.</strong> La carte annonçait « Billet », puis
 * « Référence 7F2K-0931 », puis « Événement : 9c4d1f08-… ». Le seul mot qui
 * situait le billet était un identifiant technique, et la date affichée était
 * celle de l'ÉMISSION, pas celle de la séance — « 12 mars » pour un concert du
 * 4 avril. La cause est en amont : `TicketSummary`, côté serveur, ne portait que
 * `eventId`.</p>
 *
 * <p>Comme pour les réservations, les libellés vivent ici et non dans le `.tsx`,
 * pour que le harnais exécute le vrai code et que la carte n'ait plus de table de
 * couleurs figée au niveau du module.</p>
 */

import { formatDoualaDay, formatDoualaTime } from '@/features/partner-shared/douala-time';
import type { StatusTone } from '@/features/profile/reservation-card';

const LABELS: Record<string, { label: string; tone: StatusTone }> = {
  PENDING_PAYMENT: { label: 'Paiement en attente', tone: 'warning' },
  VALID: { label: 'À venir', tone: 'success' },
  USED: { label: 'Utilisé', tone: 'neutral' },
  CANCELLED: { label: 'Annulé', tone: 'neutral' },
  REFUNDED: { label: 'Remboursé', tone: 'neutral' },
  EXPIRED: { label: 'Expiré', tone: 'neutral' },
  REVOKED: { label: 'Révoqué', tone: 'danger' },
};

export function ticketStatusLabel(status: string | null | undefined): string {
  return LABELS[String(status ?? '').toUpperCase()]?.label ?? 'État inconnu';
}

export function ticketStatusTone(status: string | null | undefined): StatusTone {
  return LABELS[String(status ?? '').toUpperCase()]?.tone ?? 'neutral';
}

/**
 * Le nom de l'événement, ou un mot neutre.
 *
 * <p>Jamais l'identifiant : un serveur plus ancien, qui ne pose pas le titre,
 * doit donner une carte pauvre, pas une carte qui montre un UUID.</p>
 */
export function ticketEventName(title: string | null | undefined): string {
  const trimmed = String(title ?? '').trim();
  return trimmed.length ? trimmed : 'Événement';
}

/**
 * Quand a lieu la séance, à l'heure de Douala.
 *
 * <p>La date de l'événement prime ; celle de l'émission ne vient qu'à défaut, et
 * elle est alors annoncée comme telle pour ne pas se faire passer pour l'horaire
 * d'entrée.</p>
 */
/**
 * « Billet 2 sur 3 », ou rien.
 *
 * <p>Rien quand la commande n'a qu'un billet : « Billet 1 sur 1 » est du bruit.
 * Rien non plus quand le serveur ne donne pas le rang, plutôt qu'une phrase à
 * trous.</p>
 */
export function seatLabel(seatIndex: number | null | undefined,
    orderSize: number | null | undefined): string | null {
  const index = Number(seatIndex ?? 0);
  const size = Number(orderSize ?? 0);
  if (!Number.isFinite(index) || !Number.isFinite(size)) return null;
  if (index < 1 || size < 2 || index > size) return null;
  return `Billet ${Math.round(index)} sur ${Math.round(size)}`;
}

export function ticketWhen(eventStartsAt: string | null | undefined,
    issuedAt?: string | null): string {
  const day = eventStartsAt ? formatDoualaDay(eventStartsAt) : '—';
  if (day !== '—') return `${day} à ${formatDoualaTime(eventStartsAt)}`;
  if (!issuedAt) return 'Date non communiquée';
  const issued = formatDoualaDay(issuedAt);
  return issued === '—' ? 'Date non communiquée' : `Obtenu le ${issued}`;
}
