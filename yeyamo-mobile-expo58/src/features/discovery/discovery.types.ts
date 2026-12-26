export type DiscoveryType = 'DESTINATION' | 'PLACE' | 'EXPERIENCE' | 'EVENT' | 'CONTENT' | 'ARTWORK' | 'ARTISAN' | 'CULTURE' | 'LANGUAGE' | 'TRADITION';
export interface DiscoveryItem { id: string; sourceId: string; type: DiscoveryType; title: string; description: string | null; categoryCode: string | null; regionCode: string | null; city: string | null; countryCode: string | null; languageCodes: string | null; artisanId: string | null; verificationStatus: string | null; availabilityStatus: string | null; priceMin: string | number | null; priceMax: string | number | null; /**
   * 3b.1 b : l'identifiant de l'élément CHEZ SON PROPRIÉTAIRE.
   *
   * <p>`sourceId` vaut « catalog:&lt;assetId&gt; » — l'identifiant du CATALOGUE,
   * pas celui du lieu. Ouvrir une fiche avec lui donnait 404 : « Hôtel Mont
   * Febe » porte `0e6838f8` au catalogue et `30603b89` chez place-service.</p>
   *
   * <p>Facultatif : nul pour tout document projeté avant la migration V5 de
   * discovery, et la navigation retombe alors sur `sourceId` comme avant.</p>
   */
  externalId?: string | null;
  /** 3b.2 b : l'identifiant du média de couverture, jamais une URL. */
  coverMediaId?: string | null;
  interactionTargetId?: string; viewerFeedbackType?: 'INTERESTED' | 'NOT_INTERESTED' | null; }
export interface DiscoveryPage { page: number; size: number; hasNext: boolean; items: DiscoveryItem[]; generatedAt: string; }

export interface DiscoverySearchParams {
  q?: string;
  type?: DiscoveryType;
  categoryCode?: string;
  regionCode?: string;
  countryCode?: string;
  adminLevel1Id?: string;
  cityId?: string;
  languageCode?: string;
  cultureType?: string;
  availability?: boolean;
  verified?: boolean;
  lat?: number;
  lng?: number;
  radiusKm?: number;
  page?: number;
  size?: number;
}
