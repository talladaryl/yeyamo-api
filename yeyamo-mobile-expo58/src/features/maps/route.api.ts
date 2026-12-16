import { apiGet } from '@/services/api/client';
import type { AppApiError } from '@/types/api.types';
import { decodePolyline, type LatLng } from '@/utils/polyline';
import type { RouteErrorCode } from './route-format';

/**
 * L'itinéraire, calculé par le serveur (C6 R1 et R2).
 *
 * <p>La clé Google ne quitte jamais le serveur : l'application demande un trajet
 * à `GET /api/v1/geo/route` et reçoit une distance, une durée et une trace
 * encodée. Aucune clé, aucune URL de fournisseur, rien à configurer dans
 * l'application.</p>
 *
 * <p>Un seul appel par ouverture d'écran. Le serveur garde dix minutes, limite à
 * vingt par minute et par personne et plafonne la journée ; côté application, le
 * cache de React Query empêche qu'un simple changement d'onglet rappelle.</p>
 */

export interface RouteRequest {
  origin: LatLng;
  destination: LatLng;
  mode: 'DRIVE' | 'WALK';
}

export interface Route {
  distanceMeters: number;
  durationSeconds: number;
  /** Les points de la trace, déjà décodés. Vide quand le serveur n'en a pas. */
  points: LatLng[];
  origin: LatLng;
  destination: LatLng;
}

/** La réponse du serveur, champ pour champ. */
interface BackendRoute {
  distanceMeters: number | null;
  durationSeconds: number | null;
  encodedPolyline: string | null;
  origin: { latitude: number; longitude: number } | null;
  destination: { latitude: number; longitude: number } | null;
}

/**
 * L'erreur que l'écran sait lire : un code, et rien d'autre.
 *
 * <p>Le message du serveur n'est pas réutilisé pour décider : c'est le code qui
 * commande le repli, et il est stable.</p>
 */
export class RouteRequestError extends Error {
  readonly code: RouteErrorCode | string;

  constructor(code: RouteErrorCode | string, message: string) {
    super(message);
    this.name = 'RouteRequestError';
    this.code = code;
  }
}

/** Le trajet entre deux points. Un appel, une réponse. */
export async function fetchRoute(request: RouteRequest): Promise<Route> {
  try {
    const response = await apiGet<BackendRoute>('/geo/route', {
      params: {
        originLat: request.origin.latitude,
        originLng: request.origin.longitude,
        destinationLat: request.destination.latitude,
        destinationLng: request.destination.longitude,
        mode: request.mode,
      },
    });
    return {
      distanceMeters: Number(response?.distanceMeters ?? 0),
      durationSeconds: Number(response?.durationSeconds ?? 0),
      points: decodePolyline(response?.encodedPolyline),
      origin: response?.origin ?? request.origin,
      destination: response?.destination ?? request.destination,
    };
  } catch (failure) {
    throw asRouteError(failure);
  }
}

/**
 * Traduit une panne de transport en code d'itinéraire.
 *
 * <p>Un réseau coupé n'a pas de code serveur : il devient
 * `ROUTE_UNAVAILABLE`, parce que l'écran doit en faire exactement la même
 * chose — tracer la ligne droite et le dire.</p>
 */
function asRouteError(failure: unknown): RouteRequestError {
  if (failure instanceof RouteRequestError) return failure;
  const error = failure as Partial<AppApiError> | undefined;
  const code = typeof error?.code === 'string' && error.code ? error.code : 'ROUTE_UNAVAILABLE';
  const message = typeof error?.message === 'string' && error.message
    ? error.message
    : 'Le calcul d’itinéraire est momentanément indisponible.';
  return new RouteRequestError(code, message);
}
