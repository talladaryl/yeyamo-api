export type CountryStatus = 'LIVE' | 'BETA' | 'COMING_SOON' | 'DISABLED';

export type CountryFeatureCode =
  | 'registrationEnabled'
  | 'contentPublishingEnabled'
  | 'placePublishingEnabled'
  | 'eventFeatureEnabled'
  | 'partnerOnboardingEnabled'
  | 'paymentsEnabled'
  | 'bookingEnabled'
  | 'ticketingEnabled'
  | 'artisanCommerceEnabled'
  | 'cultureModuleEnabled';

export type DiscoveryScope = 'LOCAL' | 'COUNTRY' | 'AFRICA' | 'TRAVEL';

/**
 * Explicit country-resolution lifecycle for authenticated Create flows.
 * A country from SecureStore is only a temporary display value; the profile
 * response remains authoritative once a backend session is restored.
 */
export type CountryResolutionStatus =
  | 'PROFILE_LOADING'
  | 'COUNTRY_LOADING'
  | 'COUNTRY_MISSING'
  | 'COUNTRY_ERROR'
  | 'COUNTRY_READY';

export interface CountryConfiguration {
  code: string;
  name: string;
  flag: string;
  status: CountryStatus;
  currencies: string[];
  defaultCurrencyCode: string;
  callingCode: string | null;
  timezones: string[];
  defaultTimezone: string;
  languages: string[];
  features: Record<CountryFeatureCode, boolean>;
}

export interface CountrySummary {
  code: string;
  name: string;
  flag: string;
  status: CountryStatus;
  registrationEnabled: boolean;
  defaultCurrencyCode: string;
  defaultTimezone: string;
  defaultLanguageCode: string;
  callingCode: string | null;
}

export interface CountryCity {
  id: string;
  countryCode: string;
  administrativeAreaId: string | null;
  name: string;
  slug: string;
  active: boolean;
}

/**
 * Geographic references owned by country-config-service.  Their identifiers
 * are passed through to write APIs; a rendered name is never used as an ID.
 */
export interface CountryAdministrativeArea {
  id: string;
  countryCode: string;
  parentId: string | null;
  level: number;
  name: string;
  slug: string;
  active: boolean;
  /**
   * Les noms officiels par langue, tels que le serveur les renvoie (T2).
   *
   * <p>`AdministrativeAreaDto.localizedNames` les porte depuis l'origine, et les
   * dix régions sont semées avec leur nom anglais. Le mobile ne les lisait
   * nulle part. Toute lecture passe par `areaName(area, language)`.</p>
   */
  localizedNames?: Record<string, string> | null;
}

export interface CountryLocality {
  id: string;
  countryCode: string;
  administrativeAreaId: string | null;
  cityId: string;
  name: string;
  slug: string;
  active: boolean;
  /**
   * Les noms officiels par langue, tels que le serveur les renvoie (T2).
   *
   * <p>`AdministrativeAreaDto.localizedNames` les porte depuis l'origine, et les
   * dix régions sont semées avec leur nom anglais. Le mobile ne les lisait
   * nulle part. Toute lecture passe par `areaName(area, language)`.</p>
   */
  localizedNames?: Record<string, string> | null;
}

export interface UserCountryPreferences {
  countryCode: string | null;
  cityId: string | null;
  preferredLanguageCode: string | null;
  timezone: string | null;
  preferredCurrencyCode: string | null;
  contentCountries: string[];
  contentLanguages: string[];
  localRadiusKm: number | null;
  discoverAfricanContent: boolean;
}

export interface CountryState {
  selectedCountryCode: string | null;
  countryConfiguration: CountryConfiguration | null;
  selectedCityId: string | null;
  preferredLanguageCode: string | null;
  discoveryScope: DiscoveryScope;
  isHydrated: boolean;
  resolutionStatus: CountryResolutionStatus;
  configurationError: 'unavailable' | null;
  /**
   * Incremente a chaque reprise volontaire de l'amorcage pays. Les effets de
   * `_layout.tsx` verrouillent `/users/me` sur la paire
   * (identifiant authentifie, bootstrapAttempt) : une meme tentative ne peut
   * donc jamais boucler, mais une nouvelle tentative relance la chaine.
   */
  bootstrapAttempt: number;
  hydrate: () => Promise<void>;
  reset: () => Promise<void>;
  setProfileLoading: () => void;
  /** Repasse en PROFILE_LOADING et incremente `bootstrapAttempt`. */
  retryCountryBootstrap: () => void;
  selectCountry: (configuration: CountryConfiguration) => Promise<void>;
  applyProfilePreferences: (preferences: UserCountryPreferences) => Promise<void>;
  markConfigurationUnavailable: () => void;
  setSelectedCityId: (cityId: string | null) => Promise<void>;
  setPreferredLanguageCode: (languageCode: string | null) => Promise<void>;
  setDiscoveryScope: (scope: DiscoveryScope) => Promise<void>;
}
