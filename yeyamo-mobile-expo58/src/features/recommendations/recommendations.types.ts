import type { DiscoveryItem, DiscoveryType } from '@/features/discovery/discovery.types';

export type RecommendationKind = DiscoveryType;

export interface RecommendationItem {
  targetId: string;
  kind: RecommendationKind;
  title: string;
  categoryCode: string | null;
  regionCode: string | null;
  latitude: number | null;
  longitude: number | null;
  score: { total: number; components: Record<string, number> };
  viewerState: { feedbackType: 'INTERESTED' | 'NOT_INTERESTED' | null };
}

export interface RecommendationPage {
  page: number;
  size: number;
  hasNext: boolean;
  items: RecommendationItem[];
  generatedAt: string;
  /**
   * PROVISOIRE (T2-B 5.2) — vrai quand recommendation-service n'a pas repondu.
   *
   * <p>Le serveur ne renvoie jamais ce champ : il est pose par le client quand
   * il absorbe une panne du service de recommandation. Sans lui, une absence de
   * service et une absence de recommandations se ressemblaient — les deux
   * donnaient une liste vide — et « Pour vous » restait vide sans rien dire.</p>
   *
   * <p>A RETIRER une fois recommendation-service demarre et stable : il n'aura
   * alors plus jamais de raison d'etre vrai.</p>
   */
  degraded?: boolean;
}

export interface RecommendationRequest {
  latitude?: number;
  longitude?: number;
  languageCodes?: string[];
  context?: string;
  page?: number;
  size?: number;
}

/** Reuse the existing discovery cards and detail routing without fabricating data. */
export function recommendationAsDiscoveryItem(item: RecommendationItem): DiscoveryItem {
  return {
    id: `recommendation:${item.kind}:${item.targetId}`,
    sourceId: `${item.kind.toLowerCase()}:${item.targetId}`,
    type: item.kind,
    title: item.title,
    description: item.categoryCode,
    categoryCode: item.categoryCode,
    regionCode: item.regionCode,
    city: null,
    // The current recommendation contract does not return a country.  Do not
    // infer one on the client: the backend profile filters it server-side.
    countryCode: null,
    languageCodes: null,
    artisanId: item.kind === 'ARTISAN' ? item.targetId : null,
    verificationStatus: null,
    availabilityStatus: null,
    priceMin: null,
    priceMax: null,
    interactionTargetId: item.targetId,
    viewerFeedbackType: item.viewerState?.feedbackType ?? null,
  };
}
