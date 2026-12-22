/**
 * CP 7.1 — ce que le tableau de bord partenaire sait calculer.
 *
 * <p>Constat de Daryl : « Statistiques » n'affichait que les vues.</p>
 *
 * <p>La série quotidienne de `GET /analytics/partners/{id}/dashboard` porte
 * pourtant bien plus : vues, réservations, avis, note moyenne, valeur brute des
 * réservations et passages. Ce module l'agrège sur une période, sans React :
 * c'est lui que le harnais exerce.</p>
 *
 * <p><strong>Rien n'est inventé.</strong> Un indicateur que le serveur ne rend
 * pas vaut `null`, et la carte affiche alors un tiret — jamais un zéro, qui se
 * lirait comme une mesure.</p>
 */
import type { PartnerAnalyticsPoint } from './partner.api';

/** Les deux fenêtres proposées. La série est quotidienne. */
export type DashboardPeriod = 7 | 30;

export type PeriodTotals = {
  /** Jours réellement couverts par la série dans la fenêtre. */
  days: number;
  views: number | null;
  bookings: number | null;
  reviews: number | null;
  /** Moyenne pondérée par le nombre d'avis, ou null sans aucun avis. */
  averageRating: number | null;
  grossBookingValue: number | null;
  checkIns: number | null;
};

/** Le jour de `statDate`, à minuit UTC, ou null si la date est illisible. */
export function dayOf(statDate: string): number | null {
  const parsed = Date.parse(statDate.length === 10 ? `${statDate}T00:00:00Z` : statDate);
  if (!Number.isFinite(parsed)) return null;
  return Math.floor(parsed / 86_400_000);
}

/**
 * Les points qui tombent dans les `period` derniers jours, `reference` compris.
 *
 * <p>`reference` est passé plutôt que lu de l'horloge : un test doit pouvoir
 * fixer le jour, et deux cartes affichées ensemble doivent compter la même
 * période même si minuit tombe entre les deux.</p>
 */
export function pointsInPeriod(
  points: readonly PartnerAnalyticsPoint[],
  period: DashboardPeriod,
  reference: Date,
): PartnerAnalyticsPoint[] {
  const today = Math.floor(reference.getTime() / 86_400_000);
  const oldest = today - (period - 1);
  return points.filter((point) => {
    const day = dayOf(point.statDate);
    return day !== null && day >= oldest && day <= today;
  });
}

/** Somme d'un champ, ou null si aucun point ne le porte. */
function total(points: readonly PartnerAnalyticsPoint[], pick: (point: PartnerAnalyticsPoint) => unknown): number | null {
  let sum = 0;
  let seen = false;
  for (const point of points) {
    const value = pick(point);
    if (typeof value === 'number' && Number.isFinite(value)) {
      sum += value;
      seen = true;
    }
  }
  return seen ? sum : null;
}

export function totalsFor(
  points: readonly PartnerAnalyticsPoint[],
  period: DashboardPeriod,
  reference: Date,
): PeriodTotals {
  const window = pointsInPeriod(points, period, reference);
  const reviews = total(window, (point) => point.totalReviews);
  // La note moyenne se pondère par le nombre d'avis du jour : une moyenne de
  // moyennes donnerait le même poids à un jour d'un avis et à un jour de cent.
  let ratingWeight = 0;
  let ratingSum = 0;
  for (const point of window) {
    if (typeof point.avgRating === 'number' && Number.isFinite(point.avgRating)
        && typeof point.totalReviews === 'number' && point.totalReviews > 0) {
      ratingSum += point.avgRating * point.totalReviews;
      ratingWeight += point.totalReviews;
    }
  }
  return {
    days: window.length,
    views: total(window, (point) => point.totalViews),
    bookings: total(window, (point) => point.totalBookings),
    reviews,
    averageRating: ratingWeight > 0 ? ratingSum / ratingWeight : null,
    grossBookingValue: total(window, (point) => point.grossBookingValue),
    checkIns: total(window, (point) => point.totalCheckIns),
  };
}

/**
 * Un nombre au format français, ou un tiret quand la donnée n'existe pas.
 *
 * <p>Le tiret et le zéro ne disent pas la même chose : « 0 vue » est une mesure,
 * « — » veut dire que personne ne l'a mesurée.</p>
 */
export function formatCount(value: number | null | undefined): string {
  if (typeof value !== 'number' || !Number.isFinite(value)) return '—';
  return Math.round(value).toLocaleString('fr-FR');
}

/** Une note sur cinq, à une décimale, virgule française. */
export function formatRating(value: number | null | undefined): string {
  if (typeof value !== 'number' || !Number.isFinite(value)) return '—';
  return `${value.toFixed(1).replace('.', ',')} / 5`;
}

/** Un montant, sans décimales : les sommes en FCFA n'en portent pas. */
export function formatAmount(value: number | null | undefined, currency = 'FCFA'): string {
  if (typeof value !== 'number' || !Number.isFinite(value)) return '—';
  return `${Math.round(value).toLocaleString('fr-FR')} ${currency}`;
}
