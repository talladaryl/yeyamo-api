import { apiGet } from '@/services/api/client';
import { targetIdOf } from '@/features/discovery/discovery.navigation';
import { type Category, type Region, type TrendingPlace } from './types';
import { mediaThumbnailUrl } from '@/services/api/contracts';

interface BackendRegion {
  id: number;
  name: string;
  slug: string;
  code: string;
  description: string | null;
  coverImage: string | null;
}

interface BackendCategory {
  id: number;
  name: string;
  slug: string;
  icon: string | null;
  children: BackendCategory[];
}

interface DiscoveryDocument {
  sourceId: string;
  /** 3b.1 b : l'identifiant du lieu chez place-service. Nul avant la migration V5. */
  externalId?: string | null;
  /** 3b.2 b : l'identifiant du média de couverture, jamais une URL. */
  coverMediaId?: string | null;
  title: string;
  categoryCode: string | null;
  regionCode: string | null;
  city: string | null;
  latitude: number | null;
  longitude: number | null;
}
interface DiscoveryPage { items: DiscoveryDocument[]; page: number; size: number; hasNext: boolean; }

function mapCategory(item: BackendCategory): Category {
  return {
    id: item.slug || String(item.id),
    label: item.name,
    icon: item.icon || 'location',
    iconLibrary: 'ionicons',
  };
}

function mergeCategories(remote: Category[]): Category[] {
  // In a real session, only categories returned by the backend are displayed.
  // Editorial/demo definitions stay in the explicit demo data path.
  return remote;
}

export const exploreApi = {
  getRegions: async (): Promise<Region[]> =>
    (await apiGet<BackendRegion[]>('/regions')).map((item) => ({
      id: item.id,
      code: item.code,
      name: item.name,
      description: item.description ?? '',
      places_count: 0,
      events_count: 0,
      experiences_count: 0,
      cover_image_url: item.coverImage ?? '',
      coordinates: { latitude: 0, longitude: 0 },
    })),

  getCategories: async (): Promise<Category[]> => {
    const items = await apiGet<BackendCategory[]>('/categories');
    return mergeCategories(items.flatMap((item) => [mapCategory(item), ...item.children.map(mapCategory)]));
  },

  getTrending: async (regionCode?: string): Promise<TrendingPlace[]> =>
    (await apiGet<DiscoveryPage>('/discovery/trending', { params: { type: 'PLACE', size: 20, ...(regionCode ? { regionCode } : {}) } })).items.map(
      (item) => ({
        // 3b.1 b : l'identifiant du LIEU chez place-service, et non celui du
        // catalogue -- c'est lui que `GET /api/v1/places/{id}` attend.
        id: targetIdOf(item),
        name: item.title,
        city: item.city ?? '',
        region_id: item.regionCode ?? '',
        category: item.categoryCode ?? '',
        // 3b.2 c : la couverture du lieu, quand discovery en porte une. L'URL
        // est produite ici, jamais stockee -- une URL signee a une duree de vie.
        image_url: item.coverMediaId ? mediaThumbnailUrl(item.coverMediaId) : null,
      }),
    ),
};
