import type { EntityId, MediaAttachment } from '@/types/api.types';

export interface PlaceSummary {
  id: EntityId;
  name: string;
  category: {
    id: EntityId;
    name: string;
    icon: string;
  };
  address: string;
  city: string;
  region: string;
  latitude: number;
  longitude: number;
  photos: string[];
  cover_photo_url: string;
  rating: number;
  reviews_count: number;
  price_range: number;
  amenities: string[];
  opening_hours: string[];
  phone: string | null;
  website: string | null;
  is_verified: boolean;
  is_favorited: boolean;
  is_priority?: boolean;
  created_at: string;
}

export interface UserProfile {
  id: EntityId;
  username: string;
  display_name: string;
  avatar_url: string | null;
  cover_url: string | null;
  bio: string | null;
  city: string | null;
  is_verified: boolean;
  is_partner: boolean;
  /**
   * C5 K2. Partenaire certifie : son dossier partenaire est `APPROVED`.
   *
   * <p>Distinct de `is_partner`, qui dit seulement « c'est un compte
   * professionnel » : un partenaire en attente ou suspendu est `is_partner` sans
   * etre `certified`. Absent vaut faux.</p>
   */
  certified?: boolean;
  followers_count: number;
  following_count: number;
  posts_count: number;
  is_following: boolean;
  is_followed_by: boolean;
  created_at: string;
  /**
   * T2-A 1.3. Si le CONTENU de ce compte est ouvert au spectateur.
   *
   * <p>Faux pour un compte privé ou réservé à ses abonnés : l'en-tête reste
   * nommé — nom, avatar, badge, bouton « Suivre » — et seules les publications,
   * les abonnés et les abonnements sont masqués. Absent vaut « ouvert ».</p>
   */
  content_visible?: boolean;
}

export interface ProfilePost {
  id: EntityId;
  type: 'video' | 'image' | 'carousel' | 'text';
  thumbnail_url: string;
  media: MediaAttachment[];
  caption?: string | null;
  likes_count: number;
  views_count: number;
  created_at: string;
}

export interface UserPublication {
  id: EntityId;
  type: 'video' | 'image' | 'carousel' | 'text';
  media_url: string;
  media_id: EntityId | null;
  media_type: 'video' | 'image' | null;
  caption?: string | null;
  likes_count: number;
  views_count: number;
  is_saved: boolean;
  created_at: string;
  /** Épinglée sur le profil de son auteur (C6c P3). */
  pinned?: boolean;
  /** PUBLISHED, ARCHIVED, DRAFT… tel que servi par content-service (C6c X3). */
  status?: string | null;
}

export type Publication = UserPublication;

export interface FavoritePlace extends PlaceSummary {
  favorited_at: string;
  is_priority: boolean;
}

export interface UserEvent {
  id: EntityId;
  title: string;
  description: string | null;
  cover_image_url: string | null;
  place: Pick<PlaceSummary, 'id' | 'name' | 'city'>;
  organizer: {
    id: EntityId;
    username: string;
    display_name: string;
    avatar_url: string | null;
    is_verified: boolean;
  };
  start_date: string;
  end_date: string | null;
  max_participants: number | null;
  current_participants: number;
  participants: unknown[];
  price: number | null;
  visibility: 'public' | 'private';
  allow_strangers: boolean;
  status: 'upcoming' | 'ongoing' | 'completed' | 'cancelled';
  user_participation_status: 'going' | 'interested' | 'declined';
  created_at: string;
}

export interface EventParticipation {
  id: EntityId;
  event: UserEvent;
  status: 'confirmed' | 'pending' | 'cancelled';
  participants: unknown[];
  participants_preview?: {
    id: EntityId;
    avatar_url: string | null;
  }[];
  participants_count: number;
  total_participants?: number;
  joined_at: string;
}

export interface Reservation {
  id: EntityId;
  place: PlaceSummary;
  reference?: string;
  activity_id?: string;
  unit_price?: number | null;
  total_amount?: number | null;
  currency?: string | null;
  payment_status?: string | null;
  cancellation_reason?: string | null;
  confirmed_at?: string | null;
  cancelled_at?: string | null;
  completed_at?: string | null;
  automatic_refund_available?: boolean;
  /**
   * Present : la reservation suit les regles de P5.
   *
   * <p>La liste s'en sert pour ouvrir l'ecran de reservation d'offre, qui porte le QR,
   * les conditions et l'annulation de P5 ; les autres gardent l'ancien formulaire
   * d'annulation.</p>
   */
  offer_id?: string | null;
  /** Le debut du creneau, quand la reservation en porte un. */
  slot_starts_at?: string | null;
  /**
   * Ce que la CARTE affiche (F3.1). Nuls sur une reservation sans offre.
   *
   * <p>Avant eux, la carte n'avait que `activity_id` pour situer la
   * reservation, et elle l'affichait tel quel. Le serveur les pose en une seule
   * requete pour la page entiere.</p>
   */
  offer_title?: string | null;
  offer_location_name?: string | null;
  offer_cover_media_id?: string | null;
  /**
   * Ce qui reste a regler SUR PLACE, distinct de `total_amount`.
   *
   * <p>`total_amount` est ce qui est du EN LIGNE : il vaut zero tant que les
   * paiements sont fermes. La carte annoncait donc « 0 » pour une offre
   * payante.</p>
   */
  amount_due_on_site?: number | null;
  /** Combien de personnes sont deja entrees (F3.2) ; zero si jamais scannee. */
  checked_in_count?: number | null;
  reservation_date: string;
  guests_count: number;
  /**
   * L'etat, en minuscules.
   *
   * <p>Les trois dernieres valeurs viennent de P5 : sans elles, une reservation
   * controlee a l'entree n'avait aucun libelle.</p>
   */
  status: 'confirmed' | 'pending' | 'cancelled' | 'completed'
  | 'checked_in' | 'no_show' | 'cancelled_late';
  created_at: string;
}

export interface UserReview {
  id: EntityId;
  place: PlaceSummary;
  rating: number;
  comment: string;
  created_at: string;
  helpful_count: number;
}

export interface ProfileStats {
  publications_count: number;
  followers_count: number;
  following_count: number;
  /**
   * Le total des « j'aime » reçus sur les publications publiées du compte (P4).
   *
   * <p>Il remplace « Publications » dans les statistiques du profil. Nul tant que
   * la réponse n'est pas arrivée : la statistique affiche alors un tiret plutôt
   * qu'un zéro, qui serait un mensonge.</p>
   */
  likes_received_count?: number | null;
}
