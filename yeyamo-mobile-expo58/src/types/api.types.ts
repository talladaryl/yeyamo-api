// ─── Generic API Wrappers ───────────────────────────────────────────────────

export interface ApiResponse<T> {
  data: T;
  message?: string;
  status: number;
}

export interface PaginatedResponse<T> {
  data: T[];
  meta: {
    current_page: number;
    last_page: number;
    per_page: number;
    total: number;
  };
  links: {
    first: string | null;
    last: string | null;
    prev: string | null;
    next: string | null;
  };
}

export interface ApiError {
  code?: string;
  message: string;
  details?: { field?: string; message?: string }[];
  correlationId?: string;
  errors?: Record<string, string[]>;
  status?: number;
}
/**
 * Transport class of a failure, which decides the wording when the business
 * code has no French translation, and lets a screen tell "this service is off"
 * apart from "this request was wrong".
 */
export type ApiErrorKind = 'network' | 'timeout' | 'service_unavailable' | 'server' | 'client';

export interface AppApiError {
  status?: number;
  code?: string;
  kind?: ApiErrorKind;
  message: string;
  /**
   * Les pieces KYC manquantes d'un 422 `PARTNER_DOCUMENTS_MISSING`, par exemple
   * `['OWNER_IDENTITY:NATIONAL_ID_CARD:BACK']`.
   */
  missingDocuments?: string[];
  /**
   * `details.fields` d'un 409 `EVENT_LOCKED_AFTER_SALES` : les champs que la
   * premiere vente a verrouilles, par exemple `['startAt', 'placeId']`.
   */
  lockedFields?: string[];
  /** `details.mediaIds` d'un 422 `EVENT_MEDIA_INVALID` : les images refusees. */
  invalidMediaIds?: string[];
  /**
   * `details.missing` d'un 422 `EVENT_PUBLISH_REQUIREMENTS_MISSING` :
   * `TICKET_TYPE`, `MEDIA`, ou les deux.
   */
  missingRequirements?: string[];
  /** Raw backend sentence, for development traces only — never displayed. */
  backendMessage?: string;
  /** Value of the Gateway's X-Gateway-Fallback-Reason header, when present. */
  fallbackReason?: string;
  fieldErrors?: Record<string, string>;
  correlationId?: string;
  axiosCode?: string;
  requestUrl?: string;
  method?: string;
  isNetworkError?: boolean;
  /**
   * Present uniquement sur un 403 ACCOUNT_PENDING_DELETION (X5).
   *
   * Le corps de cette erreur porte deux champs de plus que les autres, dont
   * l'ecran de connexion a besoin pour proposer la reactivation sans
   * redemander le mot de passe. La normalisation ramene toute erreur a cette
   * forme fixe, donc sans ce champ les deux valeurs seraient perdues avant
   * d'atteindre l'ecran.
   */
  accountDeletion?: {
    scheduledDeletionAt: string | null;
    reactivationToken: string;
  };
  /**
   * Essais restants, sur un 400 DELETION_CODE_INVALID (X5). Meme raison que
   * `accountDeletion` : ce champ ne survivrait pas a la normalisation.
   */
  deletionAttemptsLeft?: number;
}

declare module '@tanstack/react-query' {
  interface Register {
    defaultError: AppApiError;
  }
}

// ─── Shared Entities ────────────────────────────────────────────────────────

export type EntityId = string | number;

/**
 * L'etat du compte derriere une identite d'auteur (X5).
 *
 * `ACTIVE` : rien de particulier. `UNAVAILABLE` : profil introuvable ou
 * inaccessible. `DELETED` : compte supprime -- user-service renvoie alors le
 * libelle « Compte supprime » et aucune photo, et l'ecran ne doit proposer ni
 * avatar ni lien vers un profil qui n'existe plus.
 */
export type AccountState = 'ACTIVE' | 'UNAVAILABLE' | 'DELETED';

export interface UserSummary {
  id: EntityId;
  username: string;
  display_name: string;
  avatar_url: string | null;
  is_verified: boolean;
  user_type?: 'local' | 'diaspora' | 'partner' | string;
  /** Id du profil public, quand `id` porte l'id de connexion (messagerie). */
  profile_id?: EntityId;
  /** Absent vaut `ACTIVE` : les listes qui ne portent pas ce champ n'exposent
   * de toute facon aucun compte supprime, le serveur les filtre. */
  account_state?: AccountState;
  /**
   * C5 K2. Partenaire certifie : son dossier partenaire est `APPROVED`.
   *
   * <p>Distinct de `is_verified`, et ce n'est pas un doublon : `is_verified`
   * marque un compte verifie, `certified` marque un dossier PARTENAIRE approuve.
   * Un compte peut porter l'un, l'autre, les deux, ou aucun.</p>
   *
   * <p>Absent vaut faux : une liste qui ne porte pas ce champ n'affiche
   * simplement pas de badge.</p>
   */
  certified?: boolean;
}

export interface MediaAttachment {
  id: EntityId;
  url: string;
  thumbnail_url: string | null;
  type: 'image' | 'video';
  width: number;
  height: number;
  duration_seconds: number | null;
}
