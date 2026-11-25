import { useQuery } from '@tanstack/react-query';
import { apiGet } from '@/services/api/client';

/** `PlaceSummaryResponse` (place-service). `/places/nearby` ne rend que des lieux publiés. */
export interface PlaceCandidate {
  id: string;
  name: string;
  slug?: string | null;
  latitude: number | null;
  longitude: number | null;
  address: string | null;
  status?: string;
  categoryName?: string | null;
}

/** `DiscoveryItem`, pour la recherche par nom. */
interface DiscoveryPage {
  items: { sourceId: string; title: string; latitude: number | null; longitude: number | null; city?: string | null }[];
}

/** `CategoryResponse` (place-service) : la catégorie d'un lieu proposé. */
export interface PlaceCategoryOption {
  id: number;
  name: string;
  slug: string;
  active: boolean;
}

/** Rayon du panneau « Est-ce l'un de ces lieux ? », en kilomètres : 200 m. */
export const DUPLICATE_RADIUS_KM = 0.2;

export const placeLookupKeys = {
  nearby: (lat: number, lng: number, radiusKm: number) =>
    ['partner-events', 'places-nearby', lat.toFixed(4), lng.toFixed(4), radiusKm] as const,
  byName: (query: string) => ['partner-events', 'places-search', query.trim().toLowerCase()] as const,
  categories: () => ['partner-events', 'place-categories'] as const,
};

export const placeLookupApi = {
  nearby: (lat: number, lng: number, radiusKm = 5, limit = 20) =>
    apiGet<PlaceCandidate[]>('/places/nearby', { params: { lat, lng, radiusKm, limit } }),

  /**
   * Recherche par nom, via l'index de découverte.
   *
   * <p>place-service n'expose pas de recherche textuelle publique : `/places` filtre
   * par catégorie, région et ville, jamais par nom. `/discovery/search` est donc la
   * seule voie, et son `sourceId` porte l'identifiant du lieu — c'est déjà ainsi que
   * l'application ouvre la fiche d'un lieu trouvé par recherche.</p>
   */
  byName: async (query: string): Promise<PlaceCandidate[]> => {
    const response = await apiGet<DiscoveryPage>('/discovery/search', {
      params: { type: 'PLACE', q: query, page: 0, size: 20 },
    });
    return response.items.map((item) => ({
      id: item.sourceId.split(':').filter(Boolean).at(-1) ?? '',
      name: item.title,
      latitude: item.latitude,
      longitude: item.longitude,
      address: item.city ?? null,
    })).filter((candidate) => candidate.id.length > 0);
  },

  categories: async (): Promise<PlaceCategoryOption[]> =>
    (await apiGet<PlaceCategoryOption[]>('/categories')).filter((category) => category.active !== false),
};

/** Les lieux publiés autour d'un point. Sans point, aucune requête. */
export function useNearbyPlaces(point: { latitude: number; longitude: number } | null, radiusKm = 5) {
  return useQuery<PlaceCandidate[]>({
    queryKey: point
      ? placeLookupKeys.nearby(point.latitude, point.longitude, radiusKm)
      : ['partner-events', 'places-nearby', 'none'],
    queryFn: () => placeLookupApi.nearby(point!.latitude, point!.longitude, radiusKm),
    enabled: Boolean(point),
    staleTime: 60_000,
  });
}

/** La recherche par nom ne part qu'à partir de deux caractères. */
export function usePlaceSearch(query: string) {
  const trimmed = query.trim();
  return useQuery<PlaceCandidate[]>({
    queryKey: placeLookupKeys.byName(trimmed),
    queryFn: () => placeLookupApi.byName(trimmed),
    enabled: trimmed.length >= 2,
    staleTime: 60_000,
  });
}

export function usePlaceCategories() {
  return useQuery<PlaceCategoryOption[]>({
    queryKey: placeLookupKeys.categories(),
    queryFn: () => placeLookupApi.categories(),
    staleTime: 24 * 60 * 60 * 1000,
  });
}
