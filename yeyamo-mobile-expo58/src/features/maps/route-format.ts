/**
 * Les formats français de l'écran de trajet (C6 R2).
 *
 * <p>Fonctions pures, séparées de l'écran pour être vérifiables sans carte
 * native. Trois règles de rendu, et une décision de repli.</p>
 */

/** Les codes que le serveur peut rendre sur `GET /api/v1/geo/route`. */
export type RouteErrorCode =
  | 'ROUTE_LIMIT_REACHED'
  | 'ROUTE_NOT_FOUND'
  | 'ROUTE_UNAVAILABLE'
  | 'INVALID_REQUEST';

/**
 * Une distance, en mètres ou en kilomètres.
 *
 * <p>Sous le kilomètre, des mètres arrondis à la dizaine : « 850 m ». Au-delà,
 * un chiffre après la virgule — la virgule française, pas le point : « 4,2 km ».
 * Au-delà de cent kilomètres, plus de décimale : « 248 km », parce que
 * « 248,3 km » donne une précision que l'itinéraire n'a pas.</p>
 */
export function formatDistance(meters?: number | null): string {
  if (typeof meters !== 'number' || !Number.isFinite(meters) || meters < 0) return '—';
  if (meters < 1_000) {
    const rounded = Math.max(10, Math.round(meters / 10) * 10);
    return `${rounded} m`;
  }
  const kilometers = meters / 1_000;
  if (kilometers >= 100) return `${Math.round(kilometers)} km`;
  return `${kilometers.toFixed(1).replace('.', ',')} km`;
}

/**
 * Une durée, en minutes ou en heures.
 *
 * <p>Sous l'heure, des minutes : « 12 min ». Au-delà, heures et minutes sur deux
 * chiffres : « 1 h 05 ». Moins d'une minute reste « 1 min » : « 0 min » se lit
 * comme une absence de réponse.</p>
 */
export function formatDuration(seconds?: number | null): string {
  if (typeof seconds !== 'number' || !Number.isFinite(seconds) || seconds < 0) return '—';
  const minutes = Math.max(1, Math.round(seconds / 60));
  if (minutes < 60) return `${minutes} min`;
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  return `${hours} h ${String(rest).padStart(2, '0')}`;
}

/** Ce que l'écran affiche à la place du trajet, par code de refus. */
export interface RouteFallback {
  /** Vrai quand la ligne droite doit être tracée. */
  showStraightLine: boolean;
  /** Le titre de l'encart, au-dessus de la carte. */
  title: string;
  /** Ce que la personne peut faire, ou comprendre. */
  message: string;
  /** Vrai quand réessayer a une chance d'aboutir. */
  retryable: boolean;
}

/**
 * Le repli à choisir pour un code donné.
 *
 * <p>Le choix se fait sur le CODE, jamais sur le message du serveur : c'est la
 * raison pour laquelle `GET /api/v1/geo/route` ne rend jamais de 500.</p>
 *
 * <p>Une seule situation n'affiche PAS de ligne droite : une requête invalide.
 * Il n'y a alors rien d'honnête à tracer — une des deux positions est fausse.
 * Dans les trois autres cas, les deux points sont bons et la distance à vol
 * d'oiseau est une information vraie.</p>
 */
export function routeFallback(code?: RouteErrorCode | string | null): RouteFallback {
  switch (code) {
    case 'ROUTE_LIMIT_REACHED':
      return {
        showStraightLine: true,
        title: 'Itinéraire indisponible pour le moment',
        message: 'Trop d’itinéraires demandés. La distance à vol d’oiseau est affichée ; réessayez dans une minute.',
        retryable: true,
      };
    case 'ROUTE_NOT_FOUND':
      return {
        showStraightLine: true,
        title: 'Aucune route connue',
        message: 'Aucun trajet routier n’a été trouvé entre ces deux points. La distance à vol d’oiseau est affichée.',
        retryable: false,
      };
    case 'INVALID_REQUEST':
      return {
        showStraightLine: false,
        title: 'Position inconnue',
        message: 'La position de départ ou d’arrivée n’est pas utilisable.',
        retryable: false,
      };
    default:
      return {
        showStraightLine: true,
        title: 'Itinéraire indisponible',
        message: 'Le calcul d’itinéraire est momentanément indisponible. La distance à vol d’oiseau est affichée.',
        retryable: true,
      };
  }
}

/** Les deux modes offerts, dans l'ordre d'affichage. */
export const TRAVEL_MODES: readonly { key: 'DRIVE' | 'WALK'; label: string; icon: string }[] = [
  { key: 'DRIVE', label: 'Voiture', icon: 'truck' },
  { key: 'WALK', label: 'À pied', icon: 'user' },
];

/**
 * La vitesse retenue pour estimer une durée à vol d'oiseau, en mètres/seconde.
 *
 * <p>Volontairement prudente : 30 km/h en voiture sur les routes de Douala et de
 * Yaoundé, 4,5 km/h à pied. Elle ne sert QUE au repli, et l'écran dit alors
 * « estimation » plutôt que d'afficher une durée comme un fait.</p>
 */
const FALLBACK_SPEED: Record<'DRIVE' | 'WALK', number> = {
  DRIVE: 30_000 / 3_600,
  WALK: 4_500 / 3_600,
};

/** Une durée approximative pour une distance à vol d'oiseau. */
export function estimateDurationSeconds(meters: number, mode: 'DRIVE' | 'WALK'): number {
  if (!Number.isFinite(meters) || meters <= 0) return 0;
  return Math.round(meters / FALLBACK_SPEED[mode]);
}
