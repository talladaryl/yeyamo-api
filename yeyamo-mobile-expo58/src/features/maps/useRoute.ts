import { useQuery } from '@tanstack/react-query';
import { fetchRoute, RouteRequestError, type Route } from './route.api';
import { isUsableCoordinate, type LatLng } from '@/utils/polyline';

/**
 * Le trajet de l'écran de carte : un appel à l'ouverture, pas un de plus (C6 R2).
 *
 * <p>C'est le garde-fou de coût côté application. Chaque appel est facturé à
 * YeYamo : il ne doit donc pas partir au retour d'arrière-plan, ni au regain de
 * focus, ni à un changement de réseau. Les quatre options ci-dessous disent
 * exactement cela, et la clé de cache arrondie fait qu'un pixel de déplacement
 * de la carte ne redemande rien.</p>
 *
 * <p>Le trajet n'est demandé que si les deux positions sont utilisables : sans
 * cela, l'ouverture d'un écran sur une sortie sans coordonnées dépenserait un
 * appel pour recevoir un 400.</p>
 */
export function useRoute(origin: LatLng | null, destination: LatLng | null, mode: 'DRIVE' | 'WALK') {
  const ready = isUsableCoordinate(origin) && isUsableCoordinate(destination);
  return useQuery<Route, RouteRequestError>({
    queryKey: ['geo', 'route', mode, key(origin), key(destination)],
    queryFn: () => fetchRoute({ origin: origin!, destination: destination!, mode }),
    enabled: ready,
    // Dix minutes : la même fenêtre que le cache du serveur. Au-delà, redemander
    // a du sens ; en deçà, c'est un appel payé pour la même réponse.
    staleTime: 10 * 60 * 1000,
    gcTime: 15 * 60 * 1000,
    refetchOnMount: false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
    // Un refus est un refus : réessayer trois fois consommerait trois appels du
    // quota par minute, et donnerait la même réponse.
    retry: false,
  });
}

/** La même clé que le serveur : quatre décimales, environ onze mètres. */
function key(point: LatLng | null): string {
  if (!isUsableCoordinate(point)) return 'none';
  return `${point.latitude.toFixed(4)},${point.longitude.toFixed(4)}`;
}
