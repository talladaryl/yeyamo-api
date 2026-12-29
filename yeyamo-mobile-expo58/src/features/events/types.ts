import type { EntityId, UserSummary } from '@/types/api.types';

export interface Event {
  id: EntityId;
  place_id?: EntityId;
  title: string;
  description: string | null;
  cover_image_url: string | null;
  /** Raw media id, so a card can ask for the thumbnail instead of the original. */
  cover_media_id?: string | null;
  /**
   * F2.2. La nature de la couverture, telle que le serveur la connait.
   *
   * <p>`'VIDEO'` fait apparaitre le badge de lecture sur les cartes d'Explorer et
   * sur la page. Nul ou absent : aucun badge, comme avant.</p>
   */
  cover_media_type?: string | null;
  /**
   * F1.2. Toute la galerie, dans l'ordre, couverture en premier et sans doublon.
   *
   * <p>Vide sur une reponse qui n'en porte pas : la page retombe alors sur la
   * seule couverture, comme avant.</p>
   */
  media_ids?: string[];
  start_date: string;
  end_date: string;
  start_time?: string;
  end_time?: string;
  duration_hours?: number;
  location?: string | null;
  address?: string | null;
  city?: string | null;
  /**
   * Les coordonnees recopiees sur l'evenement par event-service. Elles existent
   * meme quand `place_id` est vide : un lieu propose par un partenaire attend sa
   * verification, l'evenement reste affichable avec son point sur la carte.
   */
  latitude?: number | null;
  longitude?: number | null;
  /** `OrganizerType` : un evenement de partenaire s'affiche avec son organisateur. */
  organizer_type?: 'EXPLORER' | 'PARTNER';
  /**
   * Sortie ou événement (T2-C 2.3). Nul sur une activité d'avant T2-C : la
   * décision du bouton retombe alors sur `organizer_type`, par la même règle que
   * le serveur. Voir `decidePrimaryAction`.
   */
  activity_kind?: 'OUTING' | 'EVENT' | null;
  /**
   * L'activité est terminée, et depuis quand (T2-C 5.1).
   *
   * <p>Calculé par le serveur, jamais par l'application : la règle vit dans
   * `Event.isClosed()`. Absents d'une réponse d'avant T2-C — la décision retombe
   * alors sur `end_date`, par la même comparaison.</p>
   */
  closed?: boolean | null;
  closed_at?: string | null;
  partner_id?: string | null;
  /** `ProposedPlaceStatus` : `PENDING` tant que le lieu signale attend. */
  proposed_place_status?: 'PENDING' | 'MATCHED' | 'VALIDATED' | 'REJECTED' | null;
  organizer?: UserSummary | null;
  /**
   * L'identifiant d'AUTHENTIFICATION de l'organisateur (C6c X1).
   *
   * <p>`EventResponse.ownerUserId` était reçu mais jamais transmis : la page
   * d'une sortie ne montrait donc personne. Le nom et la photo se résolvent
   * ensuite par le même lot d'identités que le fil et les stories.</p>
   */
  organizer_auth_user_id?: string | null;
  participants_count: number;
  max_participants?: number;
  /** Derived from the server's capacity and confirmed registrations only. */
  remaining_capacity?: number;
  participants?: UserSummary[];
  interested_count?: number;
  is_participating: boolean;
  is_saved?: boolean;
  price: number | null;
  vip_price?: number;
  currency?: string | null;
  created_at: string;
  program?: EventProgramItem[];
  ticket_types?: EventTicket[];
  /** Server lifecycle state. A newly submitted event is not locally published. */
  status?: 'DRAFT' | 'PENDING' | 'PENDING_REVIEW' | 'PUBLISHED' | 'SUSPENDED' | 'REJECTED' | 'ARCHIVED' | 'CANCELLED' | 'COMPLETED';
  social_distribution?: {
    publishToFeed: boolean;
    publishToStory: boolean;
    feedStatus: string;
    storyStatus: string;
    feedPostId?: string | null;
    storyId?: string | null;
  };
}

export interface EventProgramItem {
  date: string;
  title: string;
  description?: string;
}

export interface EventTicket {
  id: string;
  type: 'standard' | 'vip';
  label: string;
  price: number;
  available: boolean;
}
