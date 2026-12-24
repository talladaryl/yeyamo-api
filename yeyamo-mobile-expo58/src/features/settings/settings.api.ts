import { apiDelete, apiGet, apiPatch, apiPut } from '@/services/api/client';

export interface BackendUserProfile {
  id: string;
  /**
   * CP 3.1. Partenaire certifie, tel que `GET /users/me` le rend desormais.
   *
   * <p>Facultatif : un serveur anterieur a CP 3.1 ne le porte pas, et absent
   * vaut faux -- aucun badge, jamais un badge a tort.</p>
   */
  certified?: boolean;
  /**
   * T2-D 1.2 : l'identifiant public, posé par le serveur.
   *
   * <p>Absent d'une réponse d'avant T2-D, et nul tant que le rattrapage n'est
   * pas passé : l'application retombe alors sur le calcul local d'avant.</p>
   */
  username?: string | null;
  displayName: string;
  avatarUrl: string | null;
  bio: string | null;
  language: 'FR' | 'EN';
  visibility: 'PUBLIC' | 'FOLLOWERS_ONLY' | 'PRIVATE';
  status: string;
  notificationsEnabled: boolean;
  locationSharingEnabled: boolean;
  preferredRegionId: number | null;
  countryCode: string | null;
  adminLevel1Id: string | null;
  adminLevel2Id: string | null;
  cityId: string | null;
  localityId: string | null;
  preferredLanguageCode: string | null;
  timezone: string | null;
  preferredCurrencyCode: string | null;
  contentCountries: string[];
  contentLanguages: string[];
  localRadiusKm: number | null;
  discoverAfricanContent: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface UpdateBackendProfile {
  displayName: string;
  avatarUrl: string | null;
  bio: string | null;
  language: 'FR' | 'EN';
  visibility: 'PUBLIC' | 'FOLLOWERS_ONLY' | 'PRIVATE';
}

export interface UpdateBackendLocation {
  countryCode: string;
  adminLevel1Id?: string | null;
  adminLevel2Id?: string | null;
  cityId?: string | null;
  localityId?: string | null;
  timezone?: string | null;
}

export const settingsApi = {
  getProfile: () => apiGet<BackendUserProfile>('/users/me'),
  updateProfile: (profile: UpdateBackendProfile) =>
    apiPut<BackendUserProfile>('/users/me', profile),
  updatePreferences: (input: {
    notificationsEnabled: boolean;
    locationSharingEnabled: boolean;
    preferredRegionId: number | null;
  }) => apiPatch<BackendUserProfile>('/users/me/preferences', input),
  updateLocation: (input: UpdateBackendLocation) =>
    apiPatch<BackendUserProfile>('/users/me/location', input),
  deleteAccount: () => apiDelete<void>('/users/me'),
};
