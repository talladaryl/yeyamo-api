import {
  CANCELLATION_WINDOW_LABEL,
  CANCELLATION_WINDOW_MINUTES,
  type MyBooking,
} from './offers.types';

/**
 * Ce qu'une annulation **ferait**, d'après les conditions copiées sur la réservation.
 *
 * <p>C'est une prévision, pas une décision : elle sert à écrire la question posée avant
 * d'appeler le serveur. Le texte affiché **après** l'annulation vient de la réponse du
 * serveur (`refundDue`, `refundAmount`, `amountRetained`), jamais d'ici.</p>
 */
export type CancellationForecast =
  /** Dans le délai : remboursement intégral, traité à la main par l'équipe. */
  | { kind: 'IN_TIME'; refundAmount: number; deadline: string }
  /** Hors délai sur une table : la réservation tombe, l'acompte reste au partenaire. */
  | { kind: 'LATE_RETAINED'; amountRetained: number }
  /** Hors délai sur une activité : le serveur refusera. */
  | { kind: 'REFUSED'; windowLabel: string }
  /** Gratuite : annulable jusqu'au début du créneau, sans somme en jeu. */
  | { kind: 'FREE' }
  /** Le créneau a commencé, ou la réservation n'est plus annulable. */
  | { kind: 'CLOSED' };

/** Les états depuis lesquels une annulation a encore un sens. */
const CANCELLABLE = new Set(['PENDING', 'CONFIRMED']);

/**
 * La prévision pour une réservation d'offre.
 *
 * <p>Ne s'appuie que sur la **copie** portée par la réservation : délai, type d'offre,
 * début du créneau et montant payé. Rien n'est relu sur l'offre, qui a pu changer
 * depuis — c'est précisément pourquoi le serveur recopie ses conditions.</p>
 */
export function forecastCancellation(booking: MyBooking, now = Date.now()): CancellationForecast {
  if (!CANCELLABLE.has(booking.status)) return { kind: 'CLOSED' };

  const startsAt = booking.slotStartsAt ? new Date(booking.slotStartsAt).getTime() : null;
  const paid = booking.totalAmount ?? 0;

  // Une réservation gratuite s'annule jusqu'au début du créneau : aucune somme en jeu.
  if (paid <= 0) {
    if (startsAt !== null && now >= startsAt) return { kind: 'CLOSED' };
    return { kind: 'FREE' };
  }

  const deadline = booking.cancellationDeadline ? new Date(booking.cancellationDeadline).getTime() : null;
  if (deadline !== null && now <= deadline) {
    return { kind: 'IN_TIME', refundAmount: paid, deadline: booking.cancellationDeadline as string };
  }

  // Hors délai : une table perd son acompte, une activité n'est plus annulable.
  if (booking.offerKind === 'TABLE') return { kind: 'LATE_RETAINED', amountRetained: paid };

  const window = booking.cancellationWindow;
  return { kind: 'REFUSED', windowLabel: window ? CANCELLATION_WINDOW_LABEL[window] : 'le délai prévu' };
}

/**
 * La phrase des conditions, pour un récapitulatif avant paiement.
 *
 * <p>Écrite depuis l'offre, car la réservation n'existe pas encore. Les mêmes mots
 * reviennent ensuite sur la réservation, où ils sont lus dans la copie.</p>
 */
export function conditionsSentence(input: {
  kind: 'ACTIVITY' | 'TABLE';
  cancellationWindow: keyof typeof CANCELLATION_WINDOW_MINUTES;
  lateToleranceMinutes: number | null;
  paid: boolean;
}): string {
  const window = CANCELLATION_WINDOW_LABEL[input.cancellationWindow];
  if (!input.paid) {
    return 'Réservation gratuite : annulable jusqu’au début du créneau.';
  }
  if (input.kind === 'TABLE') {
    const tolerance = input.lateToleranceMinutes ?? 30;
    return `Annulation gratuite jusqu’à ${window} avant le début. Passé ce délai, ou après `
      + `${tolerance} minutes de retard, l’acompte reste acquis à l’établissement.`;
  }
  return `Annulation gratuite jusqu’à ${window} avant le début. Passé ce délai, la réservation `
    + 'n’est plus annulable.';
}

if (__DEV__) {
  // Une table hors delai perd son acompte ; une activite hors delai est refusee.
  const base = {
    id: 'b', reference: 'YY-TEST', userId: 'u', activityId: 'a', slotId: 's', quantity: 2,
    unitPrice: 7500, totalAmount: 3000, currency: 'XAF', countryCode: 'CM',
    status: 'CONFIRMED' as const, paymentStatus: 'AUTHORIZED' as const, cancellationReason: null,
    createdAt: '2026-01-01T00:00:00Z', confirmedAt: null, cancelledAt: null, completedAt: null,
    activityType: 'ACTIVITY' as const, automaticRefundAvailable: false, offerId: 'o',
    depositRate: 20, lateToleranceMinutes: 30, amountRetained: 0, checkedInAt: null,
    slotStartsAt: '2026-01-02T19:00:00Z', cancellationDeadline: '2026-01-02T17:00:00Z',
  };
  const inTime = forecastCancellation(
    { ...base, offerKind: 'TABLE', cancellationWindow: 'HOURS_2' },
    Date.parse('2026-01-02T10:00:00Z'),
  );
  if (inTime.kind !== 'IN_TIME' || inTime.refundAmount !== 3000) {
    throw new Error('forecastCancellation : dans le délai, le remboursement est intégral.');
  }
  const lateTable = forecastCancellation(
    { ...base, offerKind: 'TABLE', cancellationWindow: 'HOURS_2' },
    Date.parse('2026-01-02T18:00:00Z'),
  );
  if (lateTable.kind !== 'LATE_RETAINED' || lateTable.amountRetained !== 3000) {
    throw new Error('forecastCancellation : hors délai, une table garde son acompte.');
  }
  const lateActivity = forecastCancellation(
    { ...base, offerKind: 'ACTIVITY', cancellationWindow: 'HOURS_48' },
    Date.parse('2026-01-02T18:00:00Z'),
  );
  if (lateActivity.kind !== 'REFUSED') {
    throw new Error('forecastCancellation : hors délai, une activité n’est plus annulable.');
  }
  const free = forecastCancellation(
    { ...base, totalAmount: 0, offerKind: 'ACTIVITY', cancellationWindow: 'HOURS_48' },
    Date.parse('2026-01-02T18:00:00Z'),
  );
  if (free.kind !== 'FREE') {
    throw new Error('forecastCancellation : une réservation gratuite reste annulable.');
  }
}
