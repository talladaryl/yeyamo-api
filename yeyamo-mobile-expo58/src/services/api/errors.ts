import { isAxiosError } from 'axios';
import type { ApiErrorKind, AppApiError } from '@/types/api.types';

type JsonObject = Record<string, unknown>;
const unsafe = /(?:stacktrace|sql|hibernate|postgres|kafka|jdbc|constraint \[|relation .* does not exist|org\.|java\.)/i;

/** Diagnostic header the Gateway sets on every fallback (FallbackController). */
const FALLBACK_REASON_HEADER = 'x-gateway-fallback-reason';

const defaults: Record<number, string> = {
  400: 'La demande est invalide.', 401: 'Votre session doit être renouvelée.',
  403: "Vous n'avez pas l'autorisation nécessaire.", 404: 'La ressource demandée est introuvable.',
  409: 'Cette opération entre en conflit avec les données existantes.',
  413: 'Ce fichier est trop volumineux.',
  415: "Ce format de fichier n'est pas accepté.",
  422: 'Certaines informations sont invalides.',
  429: 'Trop de demandes ont été envoyées. Réessayez dans quelques instants.',
  500: 'Une erreur serveur est survenue. Réessayez plus tard.',
  502: 'Le serveur est momentanément indisponible. Réessayez dans quelques instants.',
  503: 'Ce service est momentanément indisponible. Réessayez dans quelques instants.',
  504: 'Le serveur met trop de temps à répondre. Réessayez.',
};

/** Fallback per transport class, used when the server code has no translation. */
const kindMessages: Record<ApiErrorKind, string | undefined> = {
  network: 'Connexion au serveur impossible. Vérifiez votre réseau.',
  timeout: 'Le serveur met trop de temps à répondre. Réessayez.',
  service_unavailable: 'Ce service est momentanément indisponible. Réessayez dans quelques instants.',
  server: 'Une erreur serveur est survenue. Réessayez plus tard.',
  client: undefined, // a 4xx is explained by its code or by defaults[status]
};

/**
 * French wording for every business code the services the app calls can return.
 *
 * <p>Collected from the {@code new *Exception("CODE", …)} sites of auth-service,
 * user-service, media-service, content-service, interaction-service,
 * event-service, messaging-service, place-service and culture-service.
 * feed-service and country-config-service raise no business code of their own.</p>
 *
 * <p>A code absent from this table never shows the backend's English sentence:
 * {@link normalizeApiError} falls back to the transport kind, then to the HTTP
 * status.</p>
 */
const serverMessages: Record<string, string> = {
  // ---- Gateway ------------------------------------------------------------
  SERVICE_UNAVAILABLE: 'Ce service est momentanément indisponible. Réessayez dans quelques instants.',
  TIME_LIMITER_TIMEOUT: 'Le serveur met trop de temps à répondre. Réessayez.',
  INTERNAL_ERROR: 'Une erreur serveur est survenue. Réessayez plus tard.',
  VALIDATION_ERROR: 'Certaines informations sont invalides.',

  // ---- auth-service -------------------------------------------------------
  INVALID_CREDENTIALS: 'Identifiant ou mot de passe incorrect.',
  LOGIN_TEMPORARILY_LOCKED: 'Trop de tentatives. Patientez une minute avant de réessayer.',
  AUTH_RATE_LIMITED: 'Trop de tentatives. Patientez une minute avant de réessayer.',
  ACCOUNT_DISABLED: 'Ce compte est désactivé.',
  EMAIL_ALREADY_USED: 'Cette adresse e-mail est déjà utilisée.',
  PHONE_ALREADY_USED: 'Ce numéro de téléphone est déjà utilisé.',
  PHONE_INVALID: "Ce numéro de téléphone n'est pas valide.",
  EMAIL_REQUIRED: 'Renseignez votre adresse e-mail.',
  EMAIL_NOT_VERIFIED: "Vérifiez votre adresse e-mail avant de continuer.",
  IDENTIFIER_REQUIRED: 'Renseignez votre identifiant.',
  WEAK_PASSWORD: 'Choisissez un mot de passe plus long, avec des chiffres et des lettres.',
  INVALID_CURRENT_PASSWORD: 'Le mot de passe actuel est incorrect.',
  PASSWORD_UNCHANGED: 'Choisissez un mot de passe différent de l’actuel.',
  INVALID_REFRESH_TOKEN: 'Votre session a expiré. Reconnectez-vous.',
  REFRESH_TOKEN_REUSE_DETECTED: 'Votre session a expiré. Reconnectez-vous.',
  SESSION_NOT_FOUND: 'Votre session a expiré. Reconnectez-vous.',
  USER_NOT_FOUND: 'Aucun compte ne correspond à ces informations.',
  PLATFORM_USER_NOT_FOUND: 'Aucun compte ne correspond à ces informations.',
  REGISTRATION_DISABLED: 'Les inscriptions sont momentanément fermées.',
  OTP_REQUIRED: 'Saisissez le code de vérification.',
  OTP_INVALID: "Ce code de vérification n'est pas valide.",
  OTP_EXPIRED: 'Ce code de vérification a expiré. Demandez-en un nouveau.',
  OTP_MAX_ATTEMPTS: 'Trop de codes incorrects. Demandez un nouveau code.',
  OTP_SERVICE_UNAVAILABLE: 'Le service de vérification est indisponible. Réessayez dans quelques instants.',
  EMAIL_DELIVERY_FAILED: "L'e-mail de vérification ne peut pas être envoyé pour le moment. Réessayez plus tard.",
  DATABASE_UNAVAILABLE: "Le service d'inscription est temporairement indisponible. Réessayez dans quelques instants.",
  OAUTH_TOKEN_REQUIRED: 'La connexion avec ce service a échoué. Réessayez.',
  OAUTH_PROVIDER_UNSUPPORTED: "Ce mode de connexion n'est pas disponible.",
  OAUTH_PROVIDER_NOT_CONFIGURED: "Ce mode de connexion n'est pas disponible.",
  OAUTH_ACCOUNT_CONFLICT: 'Un compte existe déjà avec cette adresse. Connectez-vous avec votre mot de passe.',
  OAUTH_AUTHORIZED_PARTY_INVALID: 'La connexion avec ce service a échoué. Réessayez.',
  GOOGLE_TOKEN_INVALID: 'La connexion Google a échoué. Réessayez.',
  GOOGLE_TOKEN_EXPIRED: 'La connexion Google a expiré. Réessayez.',
  APPLE_TOKEN_INVALID: 'La connexion Apple a échoué. Réessayez.',
  APPLE_TOKEN_EXPIRED: 'La connexion Apple a expiré. Réessayez.',
  TURNSTILE_REQUIRED: 'Confirmez que vous n’êtes pas un robot.',
  TURNSTILE_VERIFICATION_FAILED: 'La vérification a échoué. Réessayez.',
  TURNSTILE_PROVIDER_UNAVAILABLE: 'La vérification est indisponible. Réessayez dans quelques instants.',
  TURNSTILE_ACTION_MISMATCH: 'La vérification a échoué. Réessayez.',
  TURNSTILE_HOSTNAME_MISMATCH: 'La vérification a échoué. Réessayez.',
  COUNTRY_REQUIRED: 'Choisissez votre pays.',
  COUNTRY_NOT_FOUND: "Ce pays n'est pas reconnu.",
  COUNTRY_DISABLED: "Yeyamo n'est pas encore ouvert dans ce pays.",
  COUNTRY_COMING_SOON: "Yeyamo arrive bientôt dans ce pays.",
  COUNTRY_SERVICE_ERROR: 'La validation du pays est temporairement indisponible. Réessayez dans quelques instants.',
  CITY_NOT_FOUND_OR_INVALID: "Cette ville n'est pas reconnue.",
  TIMEZONE_INVALID: "Ce fuseau horaire n'est pas valide.",
  DISPLAY_NAME_INVALID: 'Le nom affiché doit contenir entre 2 et 50 caractères, au moins une lettre, et aucun « @ ».',

  // ---- user-service -------------------------------------------------------
  PROFILE_NOT_FOUND: 'Ce profil est introuvable.',
  PROFILE_NOT_ACCESSIBLE: "Ce profil n'est pas accessible.",
  CANNOT_FOLLOW_YOURSELF: 'Vous ne pouvez pas vous abonner à vous-même.',
  CANNOT_FOLLOW_BLOCKED_USER: 'Vous ne pouvez pas vous abonner à ce profil.',
  CANNOT_BLOCK_YOURSELF: 'Vous ne pouvez pas vous bloquer vous-même.',
  CANNOT_MUTE_YOURSELF: 'Vous ne pouvez pas vous masquer vous-même.',
  INVALID_INTEREST_CATEGORY: "Ce centre d'intérêt n'est pas disponible.",
  CATEGORY_VALIDATION_UNAVAILABLE: "Impossible de vérifier vos centres d'intérêt pour le moment. Réessayez dans un instant.",
  COUNTRY_CONFIGURATION_REJECTED: "Cette action n'est pas disponible dans votre pays.",
  COUNTRY_CONFIGURATION_UNAVAILABLE: 'La configuration de votre pays est momentanément indisponible. Réessayez dans un instant.',

  // ---- media-service ------------------------------------------------------
  INVALID_MEDIA_CONTENT: "Ce fichier n'est pas dans un format accepté. Essayez une photo JPEG ou PNG, ou une vidéo MP4.",
  UNSUPPORTED_MEDIA_TYPE: "Ce format de fichier n'est pas accepté.",
  UNSUPPORTED_DOCUMENT_TYPE: 'Seuls les documents PDF sont acceptés.',
  INVALID_MEDIA_SIZE: 'Ce fichier est trop volumineux.',
  MEDIA_TOO_LARGE: 'Ce fichier est trop volumineux.',
  MEDIA_DUPLICATE: 'Ce média a déjà été envoyé.',
  MEDIA_DUPLICATE_VISIBILITY_MISMATCH: 'Ce média a déjà été envoyé dans un autre contexte.',
  MEDIA_NOT_FOUND: 'Ce média est introuvable.',
  MEDIA_NOT_AVAILABLE: "Ce média n'est pas disponible.",
  MEDIA_NOT_READY: 'Ce média est encore en préparation. Réessayez dans un instant.',
  MEDIA_FORBIDDEN: "Vous n'avez pas accès à ce média.",
  MEDIA_OWNER_MISMATCH: "Ce média n'est pas le vôtre.",
  MEDIA_DELETED: 'Ce média a été supprimé.',
  MEDIA_STORAGE_FAILURE: "L'envoi a échoué. Réessayez.",
  STORAGE_UNAVAILABLE: "L'envoi de médias est momentanément indisponible. Réessayez dans quelques instants.",
  QUOTA_EXCEEDED: 'Vous avez atteint votre limite d’envoi pour aujourd’hui.',
  THUMBNAIL_NOT_AVAILABLE: "L'aperçu de ce média n'est pas disponible.",
  MEDIA_CONSENT_NOT_GRANTED: 'Le consentement des personnes filmées est requis.',
  MEDIA_USAGE_NOT_ALLOWED: "Ce média ne peut pas être utilisé ici.",
  USAGE_TYPE_MISMATCH: "Ce type de fichier ne convient pas à cet usage.",
  MEDIA_BATCH_LIMIT: 'Trop de médias demandés en une fois.',
  SIGNED_URL_REQUIRED: "L'accès à ce document nécessite un lien valide.",
  SIGNED_URL_INVALID: "Ce lien n'est pas valide.",
  SIGNED_URL_EXPIRED: 'Ce lien a expiré. Rouvrez le document.',

  // ---- content-service ----------------------------------------------------
  POST_NOT_FOUND: 'Cette publication est introuvable.',
  POST_FORBIDDEN: "Vous n'avez pas accès à cette publication.",
  CAPTION_TOO_LONG: 'La légende ne peut pas dépasser 5 000 caractères.',
  STORY_NOT_FOUND: 'Cette story est introuvable.',
  STORY_FORBIDDEN: "Vous n'avez pas accès à cette story.",
  INVALID_POST_OPERATION: "Cette action n'est pas possible sur cette publication.",
  NO_ELIGIBLE_COVER_MEDIA: 'Ajoutez une photo ou une vidéo à cette publication.',
  REFERENCE_NOT_PUBLIC: "Le contenu lié n'est pas public.",
  REFERENCE_UNAVAILABLE: 'Le contenu lié est momentanément indisponible.',
  CULTURE_TARGET_INVALID: "Ce contenu culturel n'est pas valide.",
  EVENT_NOT_PUBLIC: "Cette sortie n'est pas publique.",
  EVENT_SOCIAL_MEDIA_UNAVAILABLE: 'Les médias de cette sortie sont momentanément indisponibles.',
  CONTENT_DISTRIBUTION_FAILED: 'La publication a été enregistrée mais sa diffusion a échoué.',
  PENDING_MODERATION: 'Cette publication est en cours de vérification.',

  // ---- interaction-service ------------------------------------------------
  COMMENT_NOT_FOUND: 'Ce commentaire est introuvable.',
  COMMENT_DELETED: 'Ce commentaire a été supprimé.',
  COMMENT_HIDDEN: 'Ce commentaire a été masqué.',
  COMMENT_LOCKED: 'Les commentaires sont fermés.',
  COMMENT_POST_MISMATCH: 'Ce commentaire ne correspond pas à cette publication.',
  PARENT_COMMENT_NOT_FOUND: 'Le commentaire auquel vous répondez a été supprimé.',
  INTERACTION_FORBIDDEN: "Cette action n'est pas autorisée.",
  INTERACTION_CONFLICT: 'Cette action a déjà été effectuée.',
  REVIEW_ALREADY_EXISTS: 'Vous avez déjà laissé un avis.',
  REVIEW_NOT_FOUND: 'Cet avis est introuvable.',
  REVIEW_NOT_EDITABLE: "Cet avis ne peut plus être modifié.",
  REVIEW_ELIGIBILITY_REQUIRED: 'Vous devez avoir participé pour laisser un avis.',
  REVIEW_ELIGIBILITY_UNAVAILABLE: 'Impossible de vérifier votre participation pour le moment. Réessayez dans un instant.',
  REVIEW_TARGET_NOT_FOUND: "L'élément à évaluer est introuvable.",
  REVIEW_REPORT_INVALID: 'Ce signalement est invalide.',
  BOOKING_NOT_ELIGIBLE: "Cette réservation ne permet pas cette action.",
  EVENT_NOT_COMPLETED: "Cette sortie n'est pas encore terminée.",
  REGISTRATION_NOT_CONFIRMED: "Votre inscription n'est pas confirmée.",
  CHECKIN_REQUIRED: 'Votre présence doit être enregistrée.',

  // ---- event-service ------------------------------------------------------
  EVENT_NOT_FOUND: 'Cette sortie est introuvable.',
  EVENT_FORBIDDEN: "Vous n'avez pas accès à cette sortie.",
  EVENT_PRIVATE: 'Cette sortie est privée.',
  EVENT_FULL: 'Cette sortie est complète.',
  EVENT_ALREADY_STARTED: 'Cette sortie a déjà commencé.',
  EVENT_NOT_PUBLISHED: "Cette sortie n'est pas encore publiée.",
  EVENT_NOT_MODIFIABLE: 'Cette sortie ne peut plus être modifiée.',
  ALREADY_REGISTERED: 'Vous êtes déjà inscrit à cette sortie.',
  REGISTRATION_NOT_ACTIVE: 'Les inscriptions sont fermées.',
  REGISTRATION_NOT_FOUND: 'Votre inscription est introuvable.',
  EVENT_INVITATION_REQUIRED: 'Cette sortie est sur invitation.',
  EVENT_INVITATION_INVALID: "Cette invitation n'est pas valide.",
  EVENT_INVITATIONS_UNAVAILABLE: 'Les invitations sont momentanément indisponibles.',
  EVENT_LOCATION_REQUIRED: 'Indiquez le lieu de la sortie.',
  EVENT_LOCATION_AMBIGUOUS: 'Précisez le lieu de la sortie.',
  EVENT_PARTICIPANTS_PRIVATE: 'La liste des participants est privée.',
  EVENT_PARTICIPANTS_FORBIDDEN: "Vous n'avez pas accès à la liste des participants.",
  EVENT_PUBLICATION_REVIEW_REQUIRED: 'Cette sortie doit être validée avant publication.',
  EVENT_SOCIAL_DISTRIBUTION_LOCKED: 'Le partage de cette sortie est verrouillé.',
  INVALID_DATES: 'Vérifiez les dates de la sortie.',
  CAPACITY_TOO_LOW: 'Le nombre de places est trop faible.',
  INVALID_STATUS_TRANSITION: "Cette action n'est pas possible dans l'état actuel.",
  PLACE_REQUIRED: 'Choisissez un lieu.',
  PLACE_NOT_FOUND: 'Ce lieu est introuvable.',
  PLACE_NOT_ACTIVE: "Ce lieu n'est plus disponible.",

  // ---- messaging-service --------------------------------------------------
  CONVERSATION_NOT_FOUND: 'Cette conversation est introuvable.',
  MESSAGE_NOT_FOUND: 'Ce message est introuvable.',
  MESSAGE_DELETED: 'Ce message a été supprimé.',
  MESSAGE_TOO_LONG: 'Ce message est trop long.',
  EMPTY_MESSAGE: 'Écrivez un message.',
  INVALID_MESSAGE: "Ce message n'est pas valide.",
  INVALID_MESSAGE_CONTENT: "Ce message n'est pas valide.",
  INVALID_MESSAGE_TYPE: "Ce type de message n'est pas accepté.",
  INVALID_REPLY: "Cette réponse n'est pas valide.",
  EDIT_WINDOW_EXPIRED: 'Ce message ne peut plus être modifié.',
  TOO_MANY_ATTACHMENTS: 'Trop de pièces jointes.',
  TOO_MANY_MEMBERS: 'Ce groupe a atteint sa limite de membres.',
  GROUP_TITLE_REQUIRED: 'Donnez un nom à ce groupe.',
  OWNER_CANNOT_LEAVE: 'Transférez la propriété du groupe avant de le quitter.',
  OWNER_CANNOT_BE_REMOVED: 'Le propriétaire du groupe ne peut pas être retiré.',
  DIRECT_MEMBERS_IMMUTABLE: 'Les membres d’une conversation privée ne peuvent pas changer.',
  INVALID_DIRECT_MEMBERS: 'Cette conversation est invalide.',
  SELF_CONVERSATION_FORBIDDEN: 'Vous ne pouvez pas démarrer une conversation avec vous-même.',
  PARTNER_NOT_FOUND: 'Ce partenaire est introuvable.',
  PARTNER_SERVICE_UNAVAILABLE: 'Le service partenaire est momentanément indisponible.',
  PARTNER_RESOLUTION_FAILED: 'Le service partenaire est momentanément indisponible.',

  // ---- place-service ------------------------------------------------------
  CATEGORY_NOT_FOUND: 'Cette catégorie est introuvable.',
  CITY_NOT_FOUND: 'Cette ville est introuvable.',
  CITY_INACTIVE: "Cette ville n'est pas encore disponible.",
  COUNTRY_CODE_INVALID: "Ce pays n'est pas reconnu.",
  COUNTRY_VALIDATION_UNAVAILABLE: 'La validation du pays est momentanément indisponible. Réessayez dans un instant.',
  LOCATION_VALIDATION_UNAVAILABLE: "La validation de l'adresse est momentanément indisponible. Réessayez dans un instant.",
  INVALID_LOCATION: "Cette adresse n'est pas valide.",
  MEDIA_VALIDATION_UNAVAILABLE: 'La validation des médias est momentanément indisponible. Réessayez dans un instant.',
  MEDIA_LIMIT_EXCEEDED: 'Vous avez ajouté trop de médias.',
  MEDIA_NOT_OWNED: "Ce média n'est pas le vôtre.",
  MEDIA_NOT_USABLE: 'Ce média ne peut pas être utilisé ici.',
  DUPLICATE_MEDIA_ID: 'Ce média est déjà ajouté.',
  PARTNER_FORBIDDEN: "Vous n'avez pas accès à cet espace partenaire.",
  PARTNER_NOT_APPROVED: "Ce compte partenaire n'est pas encore validé.",
  PARTNER_VALIDATION_UNAVAILABLE: 'La validation du partenaire est momentanément indisponible.',
  SUGGESTION_NOT_FOUND: 'Cette suggestion est introuvable.',
  CERTAIN_DUPLICATE: 'Ce lieu existe déjà.',
  ROUTING_UNAVAILABLE: "Le calcul d'itinéraire est momentanément indisponible.",

  // ---- culture-service ----------------------------------------------------
  CULTURE_CONTENT_NOT_FOUND: 'Ce contenu est introuvable.',
  LANGUAGE_NOT_AVAILABLE: "Cette langue n'est pas disponible.",
  LESSON_NOT_FOUND: 'Cette leçon est introuvable.',
  LESSON_NOT_STARTED: 'Commencez la leçon avant de continuer.',
  EXERCISE_NOT_FOUND: 'Cet exercice est introuvable.',
  TRANSLATION_NOT_FOUND: 'Cette traduction est introuvable.',
  DAILY_WORD_NOT_AVAILABLE: "Le mot du jour n'est pas disponible.",
  DAILY_WORD_NOT_CONFIGURED: "Le mot du jour n'est pas disponible.",
  CHALLENGE_NOT_FOUND: 'Ce challenge est introuvable.',
  CHALLENGE_NOT_ACTIVE: "Ce challenge n'est pas actif.",
  CHALLENGE_NOT_JOINED: 'Rejoignez ce challenge avant de participer.',
  CHALLENGE_ALREADY_SUBMITTED: 'Vous avez déjà participé à ce challenge.',
  CHALLENGE_LANGUAGE_MISMATCH: 'Ce challenge porte sur une autre langue.',
  SUBMISSION_NOT_FOUND: 'Cette participation est introuvable.',
  REVISION_ALREADY_SUBMITTED: 'Cette proposition a déjà été envoyée.',
  CONSENT_REQUIRED: 'Votre accord est nécessaire pour continuer.',
  MEDIA_REQUIRED: 'Ajoutez une photo ou une vidéo.',
  MEDIA_ASSOCIATION_REJECTED: 'Ce média ne peut pas être associé à ce contenu.',
  INVALID_YOUTUBE_URL: "Ce lien YouTube n'est pas valide.",
  INVALID_STATE: "Cette action n'est pas possible dans l'état actuel.",
  SENSITIVE_VISIBILITY_INVALID: 'Ce réglage de visibilité est invalide.',
  RECIPE_REVISION_CONFLICT: 'Cette recette a été modifiée entre-temps. Rechargez-la.',
  RECIPE_REVISION_UNAVAILABLE: 'Les modifications de recette sont momentanément indisponibles.',
  FORBIDDEN: "Cette action n'est pas autorisée.",
};

const object = (value: unknown): JsonObject | undefined => typeof value === 'object' && value !== null && !Array.isArray(value) ? value as JsonObject : undefined;
const text = (value: unknown) => typeof value === 'string' && value.trim() ? value.trim() : undefined;
function fields(body?: JsonObject): Record<string, string> | undefined {
  const result: Record<string, string> = {};
  const direct = object(body?.fieldErrors);
  if (direct) for (const [field, value] of Object.entries(direct)) { const message = text(value); if (message && !unsafe.test(message)) result[field] = message; }
  const errors = object(body?.errors);
  if (errors) for (const [field, value] of Object.entries(errors)) { const message = Array.isArray(value) ? text(value[0]) : text(value); if (message && !unsafe.test(message)) result[field] = message; }
  if (Array.isArray(body?.details)) for (const value of body.details) { const detail = object(value); const field = text(detail?.field); const message = text(detail?.message); if (field && message && !unsafe.test(message)) result[field] = message; }
  return Object.keys(result).length ? result : undefined;
}

/** Case-insensitive header read: Axios lowercases on native but not everywhere. */
function header(raw: unknown, name: string): string | undefined {
  const headers = object(raw);
  if (!headers) return undefined;
  for (const [key, value] of Object.entries(headers)) {
    if (key.toLowerCase() === name) return text(value);
  }
  return undefined;
}

/**
 * Classifies the failure by transport, which is what decides the wording when
 * the business code has no translation. Order matters: a timeout has no
 * response, so it has to be recognised before the no-response case.
 */
function classify(status: number | undefined, axiosCode: string | undefined, message: string | undefined, fallbackReason: string | undefined): ApiErrorKind {
  const timedOut = axiosCode === 'ECONNABORTED' || axiosCode === 'ETIMEDOUT' || /timeout/i.test(message ?? '');
  if (timedOut || status === 504) return 'timeout';
  if (!status) return 'network';
  // The Gateway sets the header on every fallback, whatever the cause: the
  // downstream service is unreachable, slow or short-circuited by the breaker.
  if (fallbackReason || status === 503 || status === 502) return 'service_unavailable';
  if (status >= 500) return 'server';
  return 'client';
}

export function normalizeApiError(error: unknown): AppApiError {
  const normalized = object(error);
  if (!isAxiosError(error) && text(normalized?.message) && (normalized?.status !== undefined || normalized?.code !== undefined)) return error as AppApiError;
  if (!isAxiosError(error)) return { message: 'Une erreur inattendue est survenue.', kind: 'client' };
  const status = error.response?.status;
  const body = object(error.response?.data);
  const code = text(body?.code) ?? text(body?.errorCode) ?? text(body?.scanResult) ?? text(body?.title);
  const correlationId = text(body?.correlationId) ?? header(error.response?.headers, 'x-correlation-id');
  const fallbackReason = header(error.response?.headers, FALLBACK_REASON_HEADER) ?? text(body?.reason);
  const kind = classify(status, error.code, error.message, fallbackReason);

  const backendMessage = text(body?.message) ?? text(body?.detail);
  // Kept for development traces only. It is never shown: the backend speaks
  // English, and a raw sentence such as "This media was already uploaded" in
  // the middle of a French screen is exactly the defect B3 fixes.
  const safeBackendMessage = backendMessage && !unsafe.test(backendMessage) ? backendMessage : undefined;

  const effectiveCode = code ?? (kind === 'service_unavailable' ? 'SERVICE_UNAVAILABLE' : undefined);
  const message =
    (effectiveCode ? serverMessages[effectiveCode] : undefined)
    ?? kindMessages[kind]
    ?? (status ? defaults[status] : undefined)
    ?? 'La demande a échoué.';

  return {
    status,
    code: effectiveCode,
    kind,
    message,
    backendMessage: safeBackendMessage,
    fallbackReason,
    fieldErrors: status === 422 || status === 400 ? fields(body) : undefined,
    correlationId,
    axiosCode: error.code,
    requestUrl: error.config?.url,
    method: error.config?.method?.toUpperCase(),
    isNetworkError: !error.response,
  };
}

/**
 * The sentence to show the user, for any thrown value.
 *
 * <p>Screens call this instead of reading {@code error.message}: a value that
 * never went through {@link normalizeApiError} — a plain {@code Error} thrown
 * by a mapper, a string, anything — would otherwise put a technical message, or
 * an English one, on screen.</p>
 */
export function getUserMessage(error: unknown): string {
  if (error === null || error === undefined) return 'Une erreur inattendue est survenue.';
  const normalized = normalizeApiError(error);
  const message = text(normalized.message);
  if (message && !unsafe.test(message)) return message;
  return 'Une erreur inattendue est survenue.';
}

/** True when the failure is a service being down rather than a bad request. */
export function isServiceUnavailable(error: unknown): boolean {
  return normalizeApiError(error).kind === 'service_unavailable';
}
