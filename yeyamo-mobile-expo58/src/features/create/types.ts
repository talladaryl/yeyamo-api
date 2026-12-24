// ─── Create Types ───────────────────────────────────────────────────────────

/**
 * Ce qu'un compte peut créer depuis l'onglet « Créer ».
 *
 * <p>T2-B 1.1 : `place` et `establishment` sont DEUX produits distincts, et une
 * seule des deux entrées est visible à la fois. `place` soumet une suggestion à
 * modération ; `establishment` publie immédiatement le lieu d'un partenaire
 * approuvé, rattaché à ce partenaire.</p>
 */
/**
 * `event` est une SORTIE, `partnerEvent` un ÉVÉNEMENT (T2-C 2.1).
 *
 * <p>L'identifiant `event` garde son nom : il route vers `/(create)/event`,
 * l'écran de création d'une sortie, et le renommer casserait cette route sans
 * rien apporter. `partnerEvent` est l'entrée nouvelle, réservée au partenaire
 * approuvé, qui mène au parcours de billetterie.</p>
 */
export type CreationType = 'publication' | 'story' | 'event' | 'partnerEvent' | 'place' | 'establishment' | 'culture' | 'artwork' | 'challenge';

export interface CreationOption {
  id: CreationType;
  title: string;
  description: string;
  icon: string;
  iconLibrary: 'ionicons' | 'material' | 'material-community';
  color: string;
}

export interface CreateEventForm {
  title: string;
  description: string;
  cover_image_url: string | null;
  cover_image_mime_type?: string | null;
  /** Kept after upload so a failed event submit retries the event, not the file. */
  cover_media_id?: string | null;
  cover_media_uri?: string | null;
  location: string;
  /** Presentation-only draft data for the event create contract. */
  location_label?: string;
  location_address?: string;
  location_mode?: 'YEYAMO_PLACE' | 'CUSTOM_LOCATION';
  /** Reference du lieu retenu dans la recherche d'adresse du serveur (C5 K3). */
  location_place_id?: string;
  latitude?: string;
  longitude?: string;
  date: string;
  time: string;
  end_time: string;
  max_participants: number;
  share_to_feed: boolean;
  share_to_story: boolean;
}

export interface EventSettings {
  visibility: 'public' | 'friends' | 'close_friends';
  allow_strangers: boolean;
  allow_comments_participants_only: boolean;
  show_participants_list: boolean;
  allow_share_outside: boolean;
  enable_waitlist: boolean;
  invited_users: string[];
}

export interface SuggestPlaceForm {
  // Step 1 - Basic Info
  name: string;
  address: string;
  manual_address: boolean;
  category: string;
  type: string;
  description: string;
  region: string;
  administrative_area_id?: string;
  
  // Step 2 - Location
  coordinates: {
    latitude: number;
    longitude: number;
  };
  city: string;
  city_id?: string;
  locality: string;
  locality_id?: string;
  route_details: string;
  
  // Step 3+ (à compléter selon les étapes suivantes)
  /** Local upload drafts. Server media identifiers are created at final submit. */
  media_assets?: SuggestionMediaDraft[];
  amenities?: string[];
  opening_hours?: string;
  phone?: string;
  website?: string;
}

export interface StoryCreation {
  media_url: string;
  media_type: 'image' | 'video';
  duration: number;
  text_overlays?: TextOverlay[];
  stickers?: Sticker[];
  drawings?: Drawing[];
  visibility: 'all' | 'close_friends';
}

export interface TextOverlay {
  id: string;
  text: string;
  x: number;
  y: number;
  fontSize: number;
  color: string;
  fontFamily?: string;
}

export interface Sticker {
  id: string;
  type: string;
  x: number;
  y: number;
  scale: number;
}

export interface Drawing {
  id: string;
  points: { x: number; y: number }[];
  color: string;
  strokeWidth: number;
}

export interface PublicationForm {
  media_urls: string[];
  media_type: 'image' | 'video' | 'carousel';
  caption: string;
  media_assets?: PublicationMediaDraft[];
  location?: string;
  tags?: string[];
  /**
   * La clé d'idempotence de la tentative en cours (R1).
   *
   * <p>Une seule par appui sur « Publier », réutilisée par tous les nouveaux essais
   * de la même publication. Elle est renouvelée quand la personne modifie son
   * contenu : ce n'est alors plus la même publication.</p>
   */
  idempotency_key?: string;
  /**
   * Le brouillon déjà créé côté serveur, s'il existe (R1).
   *
   * <p>Conservé pour que « Réessayer » reprenne à l'étape qui a échoué. Sans lui, un
   * échec à `/publish` faisait recréer un brouillon, donc deux publications.</p>
   */
  draft_post_id?: string;
  /** Les médias déjà envoyés, par URI locale : un nouvel essai ne les renvoie pas. */
  uploaded_media_ids?: Record<string, string>;
  /**
   * L'élément associé, tel que l'étape « Associer à » l'a choisi (CP 2.2).
   *
   * <p>Conservé dans le brouillon pour la même raison que la légende : un
   * remontage de l'écran ne doit pas faire refaire le choix. `kind` porte le
   * type tel que l'écran le manipule — `PROVERB` et `RECIPE` partent comme cible
   * culturelle, les autres comme référence.</p>
   */
  association?: { kind: string; id: string; title: string } | null;
}

export interface SuggestionMediaDraft {
  uri: string;
  mimeType?: string | null;
  fileName?: string | null;
  type: 'image' | 'video';
}

export interface PublicationMediaDraft {
  uri: string;
  type: 'image' | 'video';
  mimeType?: string | null;
  fileName?: string | null;
  width: number;
  height: number;
  duration?: number | null;
  fileSize?: number | null;
}

export interface ArtworkDraft {
  artisanPartnerId: string;
  title: string;
  slug?: string;
  shortDescription: string;
  materials?: string;
  techniques?: string;
  story: string;
  countryCode: string;
  adminLevel1Id?: string;
  cityId?: string;
  localityId?: string;
  cultureContentId?: string;
  culturalCommunity?: string;
  yearCreated?: number;
  productionTime?: string;
  width?: string;
  height?: string;
  depth?: string;
  weight?: string;
  editionType: 'UNIQUE' | 'LIMITED_EDITION' | 'SERIES' | 'REPRODUCTION' | 'CUSTOM_ORDER';
  editionSize?: number;
  availabilityStatus: 'DISPLAY_ONLY' | 'AVAILABLE' | 'ON_ORDER' | 'RESERVED' | 'SOLD' | 'UNAVAILABLE';
  saleType?: 'FIXED_PRICE' | 'ON_REQUEST' | 'CUSTOM_ORDER' | 'AUCTION_FUTURE';
  amount?: string;
  currencyCode?: string;
  availableQuantity?: number;
  internationalShipping?: boolean;
  customOrderAllowed?: boolean;
  mediaIds: { mediaId: string; type: 'PRIMARY_IMAGE' | 'GALLERY_IMAGE' | 'VIDEO' | 'CREATION_PROCESS' | 'ARTISAN_AUDIO' | 'HISTORY_AUDIO' | 'CERTIFICATE'; displayOrder: number }[];
}
