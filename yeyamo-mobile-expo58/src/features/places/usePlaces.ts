import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { useAuthStore } from '@/features/auth/auth.store';
import { placesApi } from './places.api';
import { mockPlaces } from './mockData';
import { coarsePosition } from '@/features/places/coarse-position';
import { nearbyRadiusKm } from './distance';
import type { PlacesQuery } from './types';
import type { EntityId } from '@/types/api.types';

export function usePlaces(query: Omit<PlacesQuery, 'page'>) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useInfiniteQuery({
    queryKey: ['places', isDemo ? 'demo' : 'backend', query],
    queryFn: ({ pageParam }) =>
      isDemo
        ? Promise.resolve({
            data: mockPlaces,
            meta: {
              current_page: 1,
              last_page: 1,
              per_page: mockPlaces.length,
              total: mockPlaces.length,
            },
            links: {
              first: null,
              last: null,
              prev: null,
              next: null,
            },
          })
        : placesApi.getPlaces({ ...query, page: pageParam as number | undefined }),
    initialPageParam: undefined as number | undefined,
    enabled: isDemo || (query.lat != null && query.lng != null) || Boolean(query.search || query.city || query.categoryCode),
    getNextPageParam: (lastPage) =>
      lastPage.meta.current_page < lastPage.meta.last_page
        ? lastPage.meta.current_page + 1
        : undefined,
  });
}

/**
 * Les lieux publies autour d'une position (T2-B 5.1).
 *
 * <p><strong>Le defaut corrige.</strong> Le rail « Pres de vous » d'Explorer
 * n'utilisait AUCUNE proximite : il lisait
 * `useDiscoveryTrending({type:'PLACE', countryCode, regionCode})`, c'est-a-dire
 * les lieux en vogue du pays ou de la region, et son sous-titre le disait
 * lui-meme — « Les lieux a decouvrir dans votre pays ». Le rayon
 * `local_radius_km` du profil, reglable de 1 a 500 km dans les preferences,
 * n'etait transmis nulle part : l'aide de l'ecran l'ecrivait noir sur blanc
 * (« Elle est enregistree, mais Explorer ne transmet pas encore de coordonnees
 * ni de rayon : BACKEND_REQUIRED »).</p>
 *
 * <p>Ce hook interroge `GET /places/nearby`, qui trie par distance et ne rend
 * que des lieux `PUBLISHED`, avec le rayon du profil borne a ce que le serveur
 * accepte. Sans position, il reste desactive : il ne se rabat jamais sur une
 * position inventee.</p>
 *
 * <p>Ni la latitude ni la longitude ne sont journalisees ; elles ne figurent que
 * dans la cle de cache de react-query, qui ne quitte pas la memoire du
 * telephone.</p>
 */
export function useNearbyPlaces(position: { latitude: number; longitude: number } | null, localRadiusKm: number | null | undefined) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const radiusKm = nearbyRadiusKm(localRadiusKm);
  /*
   * H2 3.5. La position est ARRONDIE avant de quitter le telephone.
   *
   * <p>Elle partait brute, a la precision du capteur : une requete « lieux
   * proches » situait donc quelqu'un dans sa rue, alors que le rayon de
   * recherche se compte en kilometres. `coarsePosition` la ramene a un carre
   * d'environ 1,1 km de cote -- assez pour trier par distance, trop grossier
   * pour designer une adresse.</p>
   *
   * <p>La cle de cache suit la position ARRONDIE, et non la brute : deux
   * releves du meme carre partagent donc leur reponse, au lieu de relancer une
   * requete a chaque metre parcouru.</p>
   */
  const coarse = coarsePosition(position);
  return useQuery({
    queryKey: ['places', isDemo ? 'demo' : 'backend', 'nearby', coarse?.latitude ?? null, coarse?.longitude ?? null, radiusKm],
    enabled: !isDemo && coarse != null,
    staleTime: 60_000,
    queryFn: async () => {
      const response = await placesApi.getPlaces({
        lat: coarse!.latitude,
        lng: coarse!.longitude,
        radius_km: radiusKm,
      });
      return response.data;
    },
  });
}

/**
 * Les lieux proches, avec ELARGISSEMENT automatique du rayon (P1 e).
 *
 * <p><strong>Le defaut corrige.</strong> `useNearbyPlaces` n'essayait qu'UN
 * rayon -- celui du profil, 25 km par defaut -- et la section disait « aucun
 * contenu » quand il ne rendait rien, alors que le pays compte des lieux publies
 * un peu plus loin. On essaie desormais 25, puis 50, puis 100 km avant de
 * conclure.</p>
 *
 * <p>Le rayon REELLEMENT utilise est rendu avec les lieux : le sous-titre de la
 * section doit dire celui-la, et non celui qui a ete demande. Sans cela, « Dans
 * un rayon de 25 km » mentirait des que l'elargissement a joue.</p>
 *
 * <p>La position est arrondie avant de quitter le telephone, comme pour
 * `useNearbyPlaces` : `coarsePosition` la ramene a un carre d'environ 1,1 km de
 * cote. Elle n'est jamais journalisee.</p>
 */
export function useNearbyPlacesWidening(
  position: { latitude: number; longitude: number } | null,
  localRadiusKm: number | null | undefined,
) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const startRadiusKm = nearbyRadiusKm(localRadiusKm);
  const coarse = coarsePosition(position);
  return useQuery({
    queryKey: ['places', isDemo ? 'demo' : 'backend', 'nearby-widening',
      coarse?.latitude ?? null, coarse?.longitude ?? null, startRadiusKm],
    enabled: !isDemo && coarse != null,
    staleTime: 60_000,
    queryFn: () => placesApi.nearbyWidening(coarse!.latitude, coarse!.longitude, startRadiusKm),
  });
}

/**
 * Le repli de « Pres de vous » : les lieux publies de la ville du profil (T2-B 5.1).
 *
 * <p>Il n'est actif que si la personne a renseigne une ville. Sans position ET
 * sans ville, Explorer revient aux lieux en vogue de la zone choisie, et le
 * sous-titre du rail le dit.</p>
 */
export function usePlacesInCity(cityId: string | null | undefined) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useQuery({
    queryKey: ['places', isDemo ? 'demo' : 'backend', 'city', cityId ?? null],
    enabled: !isDemo && Boolean(cityId),
    staleTime: 300_000,
    queryFn: () => placesApi.placesInCity(cityId!),
  });
}

export function usePlaceDetail(placeId: EntityId) {
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  return useQuery({
    queryKey: ['place', isDemo ? 'demo' : 'backend', placeId],
    enabled: Boolean(placeId),
    queryFn: () =>
      isDemo
        ? Promise.resolve({ data: mockPlaces.find((place) => String(place.id) === String(placeId)) ?? mockPlaces[0] })
        : placesApi.getPlace(placeId),
    select: (res) => res.data,
  });
}
