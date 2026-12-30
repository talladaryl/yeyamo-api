import { isAxiosError } from 'axios';
import type { ApiErrorKind, AppApiError } from '@/types/api.types';
import type { ServerErrorCode } from './server-error-codes';
import { i18n } from '@/i18n';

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

/**
 * Ce qu'on affiche pour un code que ce fichier ne connait pas.
 *
 * <p>Jamais la phrase anglaise du serveur : « This media was already
 * uploaded » au milieu d'un ecran francais est exactement le defaut que X6
 * ferme.</p>
 */
const UNKNOWN_CODE_MESSAGE = 'Une erreur est survenue. Réessayez dans un instant.';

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
/**
 * Les codes traduits que le balayage des services Java ne retrouve pas.
 *
 * <p>`server-error-codes.ts` est derive par motifs (`new XException("CODE"`,
 * `Problem("CODE"`, ...). Ce balayage est un **minorant** : il rate les codes
 * emis autrement — par une enumeration, un assembleur, ou la configuration de
 * l'api-gateway pour `SERVICE_UNAVAILABLE` et `TIME_LIMITER_TIMEOUT`. Ces
 * codes-la sont listes ici a la main pour que le dictionnaire reste total sans
 * perdre leur traduction.</p>
 */
export const ADDITIONAL_TRANSLATED_CODES = [
  // ---- X7 : paiement Mobile Money
  'PAYMENT_PHONE_INVALID',
  'PAYMENT_DECLINED',
  'PAYMENT_EXPIRED',
  'PAYMENT_PROVIDER_UNAVAILABLE',
  'PAYMENT_ALREADY_PROCESSED',
  'REFUND_REQUIRED',
  'APPLE_TOKEN_EXPIRED',
  'APPLE_TOKEN_INVALID',
  'AUTH_RATE_LIMITED',
  'BOOKING_NOT_ELIGIBLE',
  'CHECKIN_REQUIRED',
  'COMMENT_DELETED',
  'COMMENT_HIDDEN',
  'COMMENT_LOCKED',
  'CONTENT_DISTRIBUTION_FAILED',
  'CONVERSATION_NOT_FOUND',
  'COMMENTS_DISABLED',
  'DELETE_WINDOW_EXPIRED',
  'DIRECT_MEMBERS_IMMUTABLE',
  'EDIT_WINDOW_EXPIRED',
  'EMPTY_MESSAGE',
  'EVENT_NOT_COMPLETED',
  'EVENT_NOT_PUBLIC',
  'FORBIDDEN',
  'GOOGLE_TOKEN_EXPIRED',
  'GOOGLE_TOKEN_INVALID',
  'GROUP_TITLE_REQUIRED',
  'MEMBER_BLOCKED_IN_CONVERSATION',
  // T2-A 2.2. Le blocage ENTRE COMPTES, distinct du blocage dans un groupe.
  'MESSAGING_BLOCKED',
  'PIN_LIMIT_REACHED',
  'SEND_RESTRICTED',
  'INTERACTION_CONFLICT',
  'INVALID_DIRECT_MEMBERS',
  'INVALID_MESSAGE',
  'INVALID_MESSAGE_CONTENT',
  'INVALID_MESSAGE_TYPE',
  'INVALID_POST_OPERATION',
  'INVALID_REPLY',
  'MEDIA_CONSENT_NOT_GRANTED',
  'MEDIA_DELETED',
  'MEDIA_DUPLICATE',
  'MEDIA_NOT_READY',
  'MEDIA_OWNER_MISMATCH',
  'MEDIA_TOO_LARGE',
  'MEDIA_USAGE_NOT_ALLOWED',
  'MESSAGE_DELETED',
  'MESSAGE_NOT_FOUND',
  'MESSAGE_TOO_LONG',
  'NO_ELIGIBLE_COVER_MEDIA',
  'OWNER_CANNOT_BE_REMOVED',
  'OWNER_CANNOT_LEAVE',
  'PARTNER_SERVICE_UNAVAILABLE',
  'PENDING_MODERATION',
  // F2.1 : les trois refus d'une video d'evenement. media-service rend deja une
  // phrase en francais pour chacun ; ces entrees garantissent qu'une reponse sans
  // message -- une passerelle qui ne relaie que le code, par exemple -- reste
  // comprehensible, et que la consigne a suivre est toujours dite.
  'EVENT_VIDEO_CODEC_UNSUPPORTED',
  'EVENT_VIDEO_TOO_LONG',
  'EVENT_PLACE_NOT_OWNED',
  'EVENT_PLACE_NOT_PUBLISHED',
  'EVENT_PLACE_SUSPENDED',
  'VIDEO_PROCESSING_FAILED',
  // F0.2 : rendu par place-service quand deux envois simultanes creent le
  // meme lieu et que la cle de tentative ne permet pas de designer le notre.
  'PLACE_ALREADY_EXISTS',
  'REGISTRATION_NOT_CONFIRMED',
  'SELF_CONVERSATION_FORBIDDEN',
  'SERVICE_UNAVAILABLE',
  'TIME_LIMITER_TIMEOUT',
  'TOO_MANY_ATTACHMENTS',
  'TOO_MANY_MEMBERS',
] as const;

type AdditionalErrorCode = (typeof ADDITIONAL_TRANSLATED_CODES)[number];

/** Tout code auquel une phrase francaise est associee. */
export type TranslatedErrorCode = ServerErrorCode | AdditionalErrorCode;

/**
 * **Contrat de compilation.** Le type est `Record<TranslatedErrorCode, string>`,
 * donc un code present dans `server-error-codes.ts` et absent d'ici fait
 * echouer `npx tsc --noEmit`. C'est ce qui remplace le test unitaire demande
 * par X6 : ce depot n'a ni Jest, ni `tsx`, ni `ts-node`, et X6 n'autorise
 * qu'une seule dependance nouvelle (`expo-updates`).
 */
const serverMessages: Record<TranslatedErrorCode, string> = {
  // ---- Gateway ------------------------------------------------------------
  SERVICE_UNAVAILABLE: 'Ce service est momentanément indisponible. Réessayez dans quelques instants.',
  TIME_LIMITER_TIMEOUT: 'Le serveur met trop de temps à répondre. Réessayez.',
  INTERNAL_ERROR: 'Une erreur serveur est survenue. Réessayez plus tard.',
  VALIDATION_ERROR: 'Certaines informations sont invalides.',
  INVALID_PARAMETER: 'Cette demande comporte un paramètre invalide. Réessayez.',
  MISSING_HEADER: "Cette demande n'a pas pu être traitée. Réessayez.",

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

  // ---- auth-service : suppression de compte (X5) --------------------------
  // PROFILE_NOT_FOUND est deja traduit plus bas, dans la section user-service.
  DELETION_CODE_INVALID: 'Ce code est incorrect.',
  DELETION_CODE_EXPIRED: 'Ce code a expiré. Demandez-en un nouveau.',
  DELETION_CODE_TOO_MANY_ATTEMPTS: 'Trop de codes incorrects. Demandez un nouveau code.',
  DELETION_CODE_RESEND_TOO_SOON: 'Patientez avant de demander un nouveau code.',
  DELETION_REQUEST_RATE_LIMITED: 'Trop de demandes de suppression. Réessayez plus tard.',
  ACCOUNT_PENDING_DELETION: 'Ce compte doit être supprimé. Réactivez-le pour vous connecter.',
  REACTIVATION_TOKEN_INVALID: 'Ce lien de réactivation n’est plus valide. Reconnectez-vous pour en obtenir un nouveau.',
  PARTNER_ACCOUNT_ACTIVE: 'Votre espace partenaire est encore actif. Fermez-le avant de supprimer votre compte.',

  // ---- user-service -------------------------------------------------------
  PROFILE_NOT_FOUND: 'Ce profil est introuvable.',

  // ---- Les paiements fermes en V1 (R2 lot B) ------------------------------
  //
  // Ces deux codes ne devraient normalement jamais atteindre l'utilisateur :
  // le mobile masque les parcours concernes avant d'appeler. Ils arrivent si
  // le drapeau du mobile et celui du serveur divergent -- une variable EAS
  // oubliee, un build plus ancien que le deploiement. La phrase dit donc ce
  // qui est possible, et non seulement ce qui a echoue.
  PAYMENTS_DISABLED:
    'Le paiement en ligne n’est pas encore ouvert. Réservez sans acompte : vous réglez sur place.',
  PAID_TICKETS_DISABLED:
    'Les billets payants ne sont pas encore en vente. Les billets gratuits de cet événement restent disponibles.',
  // CP 4.1. Le refus a la CREATION, adresse au partenaire : l'autre parle a l'acheteur.
  PAID_TICKETS_UNAVAILABLE:
    'Billets payants bientôt disponibles. Proposez un billet gratuit (prix 0) pour le moment.',
  PROFILE_NOT_ACCESSIBLE: "Ce profil n'est pas accessible.",
  CANNOT_FOLLOW_YOURSELF: 'Vous ne pouvez pas vous abonner à vous-même.',
  CANNOT_FOLLOW_BLOCKED_USER: 'Vous ne pouvez pas vous abonner à ce profil.',
  // T2-A 2.3. Deux codes, deux messages : celui qui a posé le blocage apprend
  // qu'il en est l'auteur et peut le retirer ; celui qui le subit n'apprend rien.
  FOLLOW_BLOCKED_BY_VIEWER:
    'Vous avez bloqué ce compte. Débloquez-le pour pouvoir vous y abonner.',
  PROFILE_BLOCKED_BY_VIEWER: 'Vous avez bloqué ce compte.',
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
  // CP 3.3.
  STORY_VIEWERS_FORBIDDEN: "Seul l'auteur d'une story voit qui l'a vue.",
  UPSTREAM_UNAVAILABLE: 'Un service nécessaire est momentanément indisponible. Réessayez dans un instant.',
  ARTWORK_PARTNER_FORBIDDEN: "Cet artisan n'est pas rattaché à votre compte partenaire.",
  INVALID_POST_OPERATION: "Cette action n'est pas possible sur cette publication.",
  NO_ELIGIBLE_COVER_MEDIA: 'Ajoutez une photo ou une vidéo à cette publication.',
  REFERENCE_NOT_PUBLIC: "Le contenu lié n'est pas public.",
  REFERENCE_UNAVAILABLE: 'Le contenu lié est momentanément indisponible.',
  CULTURE_TARGET_INVALID: "Ce contenu culturel n'est pas valide.",
  EVENT_NOT_PUBLIC: "Cette sortie n'est pas publique.",
  EVENT_SOCIAL_MEDIA_UNAVAILABLE: 'Les médias de cette sortie sont momentanément indisponibles.',
  CONTENT_DISTRIBUTION_FAILED: 'La publication a été enregistrée mais sa diffusion a échoué.',
  EVENT_VIDEO_CODEC_UNSUPPORTED:
    'Cette vidéo est dans un format que tous les téléphones ne lisent pas. '
    + 'Réenregistrez-la depuis votre galerie, puis réessayez.',
  EVENT_VIDEO_TOO_LONG:
    'Les vidéos sont limitées à 60 secondes. Raccourcissez-la, puis réessayez.',
  VIDEO_PROCESSING_FAILED:
    'La vidéo n’a pas pu être préparée, réessayez.',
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
  /*
   * F0.2. Le conflit de creation concurrente, quand aucune cle de tentative ne
   * permet de retrouver le lieu. Il remplace le 500 que la production rendait le
   * 28/12 a 12:03:56.
   */
  PLACE_ALREADY_EXISTS:
    "Ce lieu vient d’être créé. Ouvrez « Mes lieux » pour le retrouver.",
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
  // C6c G4. La phrase exacte attendue par la phase 4 : le serveur mesure les
  // soixante secondes sur SON horloge, et le mobile dit lequel des deux gestes
  // est perdu sans inventer de raison.
  EDIT_WINDOW_EXPIRED: 'Le délai de 60 secondes est dépassé.',
  DELETE_WINDOW_EXPIRED: 'Le délai de 60 secondes est dépassé.',
  SEND_RESTRICTED: 'Seuls les administrateurs peuvent envoyer des messages.',
  PIN_LIMIT_REACHED: 'Vous pouvez épingler 3 messages au maximum.',
  MEMBER_BLOCKED_IN_CONVERSATION: 'Ce compte est bloqué dans cette conversation.',
  /**
   * T2-A 2.2. Un blocage entre comptes, dans un sens ou dans l'autre.
   *
   * <p>Texte NEUTRE : il ne dit jamais lequel des deux a bloqué l'autre. Celui
   * qui a posé le blocage l'apprend ailleurs — sur le profil, avec le bouton
   * « Débloquer ».</p>
   */
  MESSAGING_BLOCKED: 'Vous ne pouvez pas échanger avec ce compte.',
  // C6c X3. Les commentaires d'une publication, fermés par son auteur.
  COMMENTS_DISABLED: 'Les commentaires sont désactivés sur cette publication.',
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
  PARTNER_NOT_APPROVED: 'Votre compte partenaire doit être validé pour effectuer cette action.',
  PARTNER_UNAVAILABLE: 'Ce partenaire n’accepte plus de réservations pour le moment.',
  OFFER_UNAVAILABLE: 'Cette offre n’est plus disponible.',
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

  // =====================================================================
  // X6 — les 143 codes que le serveur emettait sans traduction mobile.
  // Liste derivee des services Java ; voir `server-error-codes.ts`.
  // =====================================================================

  // ---- booking-service -----------------------------------------------
  SLOT_UNAVAILABLE: 'Ce créneau vient d’être pris. Choisissez-en un autre.',
  INVALID_SLOT: 'Ce créneau n’est pas valide.',
  EXPERIENCE_NOT_AVAILABLE: 'Cette expérience n’est plus disponible.',
  EXPERIENCE_NOT_BOOKABLE: 'Cette expérience ne peut pas être réservée.',
  EXPERIENCE_CAPACITY_EXCEEDED: 'Il ne reste pas assez de places pour ce nombre de personnes.',
  EXPERIENCE_CAPACITY_TOO_LOW: 'Indiquez au moins une place.',
  EXPERIENCE_CATALOG_UNAVAILABLE: 'Le catalogue des expériences est momentanément indisponible. Réessayez dans un instant.',
  EXPERIENCE_OWNER_FORBIDDEN: 'Vous ne pouvez pas réserver votre propre expérience.',
  EXPERIENCE_OWNER_VALIDATION_UNAVAILABLE: 'La vérification de l’organisateur est momentanément indisponible. Réessayez dans un instant.',
  ACTIVITY_NOT_ENDED: 'Cette activité n’est pas encore terminée.',
  INVALID_ACTIVITY_PRICING: 'Le tarif de cette activité n’est pas valide.',
  INVALID_BOOKING_TRANSITION: 'Cette action n’est pas possible sur cette réservation.',
  BOOKING_FORBIDDEN: 'Vous n’avez pas accès à cette réservation.',
  INVALID_PLACE: 'Ce lieu n’est pas valide.',
  PAYMENT_SAGA_NOT_FOUND: 'Ce paiement est introuvable. Vérifiez vos réservations avant de réessayer.',
  PAYMENT_COUNTRY_REQUIRED: 'Choisissez votre pays pour payer.',
  PAYMENT_OPERATOR_REQUIRED: 'Choisissez votre opérateur Mobile Money.',
  PAYMENT_PHONE_REQUIRED: 'Renseignez le numéro de téléphone à débiter.',
  TOKEN_REFRESH_REQUIRED: 'Votre session doit être renouvelée. Réessayez dans un instant.',

  // ---- commerce-service ----------------------------------------------
  PAYMENT_DETAILS_REQUIRED: 'Complétez les informations de paiement.',
  UNSUPPORTED_COMMERCE_SOURCE: 'Cet achat n’est pas disponible.',

  // ---- payment-service -----------------------------------------------
  PAYMENT_NOT_FOUND: 'Ce paiement est introuvable.',
  PAYMENT_GATEWAY_ERROR: 'Le paiement n’a pas abouti. Aucun montant n’a été débité. Réessayez.',
  PAYMENT_AMOUNT_MISMATCH: 'Le montant ne correspond pas. Reprenez la commande.',
  PAYMENT_CURRENCY_MISMATCH: 'La devise ne correspond pas. Reprenez la commande.',
  PAYMENT_REFERENCE_MISMATCH: 'Cette référence de paiement ne correspond pas. Reprenez la commande.',
  INVALID_AMOUNT: 'Ce montant n’est pas valide.',
  INVALID_CURRENCY: 'Cette devise n’est pas acceptée.',
  INVALID_PAYMENT_TRANSITION: 'Cette action n’est pas possible sur ce paiement.',
  INVALID_REFUND_AMOUNT: 'Ce montant de remboursement n’est pas valide.',
  INVALID_REFUND_TRANSITION: 'Ce remboursement ne peut pas être effectué maintenant.',
  IDEMPOTENCY_CONFLICT: 'Cette demande a déjà été envoyée. Vérifiez vos paiements avant de réessayer.',
  TOKEN_RENEWAL_FAILED: 'Le service de paiement est momentanément indisponible. Réessayez dans quelques instants.',
  AGGREGATOR_EMPTY_RESPONSE: 'Le service de paiement n’a pas répondu. Réessayez dans un instant.',
  INVALID_COMMAND: 'Cette demande de paiement n’est pas valide.',
  INVALID_SOURCE: 'Cette demande de paiement n’est pas valide.',
  INVALID_WEBHOOK_PAYLOAD: 'Le service de paiement est momentanément indisponible. Réessayez dans quelques instants.',
  INVALID_WEBHOOK_PROVIDER: 'Le service de paiement est momentanément indisponible. Réessayez dans quelques instants.',
  INVALID_WEBHOOK_SIGNATURE: 'Le service de paiement est momentanément indisponible. Réessayez dans quelques instants.',
  WEBHOOK_REPLAY_CONFLICT: 'Ce paiement a déjà été traité.',

  // ---- X7 : ce que la personne voit pendant un paiement Mobile Money -----
  PAYMENT_PHONE_INVALID: 'Ce numéro Mobile Money n’est pas valide. Saisissez neuf chiffres commençant par 6.',
  PAYMENT_DECLINED: 'Le paiement a été refusé. Vérifiez votre solde, puis réessayez.',
  PAYMENT_EXPIRED: 'Le délai de paiement est écoulé. Reprenez la commande.',
  PAYMENT_PROVIDER_UNAVAILABLE: 'Le service de paiement est momentanément indisponible. Réessayez dans quelques instants.',
  PAYMENT_ALREADY_PROCESSED: 'Ce paiement a déjà été traité. Vérifiez vos billets avant de réessayer.',
  // Paiement encaissé mais place perdue : le remboursement est manuel en V1,
  // donc le message dirige vers l'assistance plutôt que de promettre un délai.
  REFUND_REQUIRED: 'Votre paiement a été reçu mais la place n’était plus disponible. Contactez l’assistance pour le remboursement.',

  // ---- catalog-service -----------------------------------------------
  ARTWORK_NOT_FOUND: 'Cette œuvre est introuvable.',
  COLLECTION_NOT_FOUND: 'Cette collection est introuvable.',
  COLLECTION_ITEM_NOT_FOUND: 'Cet élément de la collection est introuvable.',
  ASSET_NOT_FOUND: 'Ce contenu est introuvable.',
  CATALOG_ASSET_NOT_FOUND: 'Ce contenu est introuvable.',
  CATALOG_REFERENCE_NOT_FOUND: 'Cette référence est introuvable.',
  CATALOG_REGION_NOT_FOUND: 'Cette région est introuvable.',
  CATALOG_PARENT_CATEGORY_NOT_FOUND: 'Cette catégorie est introuvable.',
  PLACE_NOT_AVAILABLE: 'Ce lieu n’est pas disponible.',
  INVALID_RADIUS: 'Ce rayon de recherche n’est pas valide.',
  INVALID_EXTERNAL_ASSET: 'Ce contenu externe n’est pas valide.',
  CATALOG_REFERENCE_EXISTS: 'Cette action n\'est pas disponible.',
  CATALOG_SLUG_EXISTS: 'Cette action n\'est pas disponible.',
  INVALID_REFERENCE_TYPE: 'Cette action n\'est pas disponible.',
  INVALID_SLUG:
    "Ce nom ne peut pas être transformé en adresse web. Évitez les caractères spéciaux.",

  // ---- place-service -------------------------------------------------
  REGION_NOT_FOUND: 'Cette région est introuvable.',
  DISTRICT_NOT_FOUND: 'Ce quartier est introuvable.',
  INVALID_SUGGESTION_STATUS: 'Cette suggestion ne peut pas changer d’état.',
  CATEGORY_IN_USE: 'Cette action n\'est pas disponible.',
  CATEGORY_SLUG_EXISTS: 'Cette action n\'est pas disponible.',
  CITY_IN_USE: 'Cette action n\'est pas disponible.',
  CITY_REGION_MISMATCH:
    "Cette ville n’appartient pas à la région choisie. Vérifiez la région, puis la ville.",
  CITY_SLUG_EXISTS: 'Cette action n\'est pas disponible.',
  COUNTRY_REGION_MISMATCH:
    "Le pays ne correspond pas à la région choisie.",
  DISTRICT_CITY_MISMATCH:
    "Cet arrondissement n’appartient pas à la ville choisie.",
  DISTRICT_EXISTS: 'Cette action n\'est pas disponible.',
  DISTRICT_IN_USE: 'Cette action n\'est pas disponible.',
  PLACE_PROTECTED_FIELD:
    "Ce champ ne peut pas être modifié après la publication du lieu.",
  PLACE_SLUG_EXISTS:
    "Un lieu porte déjà cette adresse web. Changez légèrement le nom du lieu.",
  REGION_IN_USE: 'Cette action n\'est pas disponible.',
  REGION_SLUG_EXISTS: 'Cette action n\'est pas disponible.',

  // ---- culture-service -----------------------------------------------
  ORIGIN_LANGUAGE_NOT_FOUND: 'Cette langue d’origine est introuvable.',
  ORIGIN_LANGUAGE_VALIDATION_UNAVAILABLE: 'La vérification de la langue est momentanément indisponible. Réessayez dans un instant.',
  RECIPE_REVISION_NOT_FOUND: 'Cette proposition de recette est introuvable.',
  RECIPE_REVISION_INVALID: 'Cette proposition de recette n’est pas valide.',
  RECIPE_REVISION_SERIALIZATION_FAILED: 'Cette proposition n’a pas pu être enregistrée. Réessayez.',
  CROSS_RECIPE_INGREDIENT_REFERENCE: 'Cet ingrédient appartient à une autre recette.',
  FOREIGN_RECIPE_INGREDIENT_ID: 'Cet ingrédient n’appartient pas à cette recette.',
  FOREIGN_RECIPE_STEP_ID: 'Cette étape n’appartient pas à cette recette.',
  CULTURE_DETAILS_TYPE_MISMATCH: 'Ce contenu culturel n’est pas du type attendu.',
  CULTURE_SLUG_EXISTS: 'Cette action n\'est pas disponible.',
  INVALID_REVIEW_DECISION: 'Cette action n\'est pas disponible.',

  // ---- referral-service ----------------------------------------------
  CODE_NOT_FOUND: 'Ce code de parrainage est introuvable.',
  CODE_UNAVAILABLE: 'Ce code de parrainage n’est plus utilisable.',
  ALREADY_INVITED: 'Cette personne a déjà été invitée.',
  INVALID_EXPIRY: 'Cette date d’expiration n’est pas valide.',
  NOT_CODE_OWNER: 'Ce code de parrainage n’est pas le vôtre.',
  FORBIDDEN_HISTORY: 'Vous n’avez pas accès à cet historique.',

  // ---- discovery-service ---------------------------------------------
  LOCATION_NOT_FOUND: 'Cette adresse est introuvable.',
  GEO_LIMIT_REACHED: 'Trop de recherches d’adresse. Patientez un instant avant de réessayer.',
  // C7 3.4. Toute panne du fournisseur de cartes -- cle refusee, facturation
  // fermee, quota, delai depasse -- arrive sous ce seul code, en 503.
  MAPS_UNAVAILABLE: 'Recherche d’adresse momentanément indisponible.',
  ADDRESS_NOT_FOUND: 'Cette adresse est introuvable.',
  INVALID_REQUEST: 'Cette recherche n’est pas valide.',
  // C6 R1. L'ecran de trajet choisit son repli sur le CODE et affiche son propre
  // encart ; ces trois phrases servent partout ailleurs -- un message d'erreur
  // generique, un journal, une bannière.
  ROUTE_LIMIT_REACHED: 'Trop d’itinéraires demandés. Patientez une minute avant de réessayer.',
  ROUTE_NOT_FOUND: 'Aucun trajet n’a été trouvé entre ces deux points.',
  ROUTE_UNAVAILABLE: 'Le calcul d’itinéraire est momentanément indisponible.',
  MAPS_PROVIDER_UNAVAILABLE: 'Le service de cartes est momentanément indisponible. Réessayez dans quelques instants.',
  MAPS_PROVIDER_FORBIDDEN: 'Le service de cartes est momentanément indisponible. Réessayez dans quelques instants.',
  MAPS_RATE_LIMITED: 'Trop de recherches d’adresse. Patientez un instant avant de réessayer.',
  REINDEX_ALREADY_RUNNING: 'Cette action n\'est pas disponible.',

  // ---- partner-service -----------------------------------------------
  ARTISAN_PROFILE_NOT_FOUND: 'Ce profil d’artisan est introuvable.',
  ARTISAN_PROFILE_EXISTS: 'Un profil d’artisan existe déjà pour ce compte.',
  ARTISAN_KYC_INCOMPLETE: 'Votre dossier est incomplet. Ajoutez les pièces demandées.',
  KYC_DOCUMENT_MISSING: 'Une pièce justificative est manquante.',
  DOCUMENT_NOT_FOUND: 'Ce document est introuvable.',
  DOCUMENT_CONTENT_INVALID: 'Ce document n’est pas lisible. Envoyez un PDF ou une photo nette.',
  ARTISAN_SPECIALTY_INVALID: 'Cette spécialité n’est pas disponible.',
  ARTISAN_TYPE_INVALID: 'Ce type d’artisan n’est pas disponible.',
  INVALID_ARTISAN_STATUS: 'Cette action du compte professionnel n\'a pas abouti.',
  PARTNER_TYPE_REQUIRED: 'Choisissez le type de votre activité.',
  PARTNER_DOCUMENT_KIND_REQUIRED: 'Choisissez le type de pièce.',
  PARTNER_DOCUMENT_SIDE_REQUIRED: 'Cette face ne correspond pas au type de pièce choisi.',
  PARTNER_DOCUMENT_SIDE_INVALID: 'Cette face ne correspond pas au type de pièce choisi.',
  PARTNER_DOCUMENT_TYPE_UNSUPPORTED: 'Format non pris en charge. Utilisez une photo JPEG ou PNG.',
  PARTNER_DOCUMENT_TOO_LARGE: 'Photo trop lourde (8 Mo au maximum).',
  PARTNER_DOSSIER_LOCKED: 'Votre dossier est en cours d’examen et ne peut plus être modifié.',
  PARTNER_DOCUMENTS_MISSING: 'Il manque une photo de votre pièce d’identité.',
  PARTNER_STATUS_TRANSITION_INVALID: 'Ce changement de statut n’est pas possible depuis l’état actuel du dossier.',
  PARTNER_STATUS_REASON_REQUIRED: 'Un motif est obligatoire.',
  EVENT_PUBLISH_REQUIREMENTS_MISSING: 'Ajoutez au moins un type de billet avant de publier votre événement.',
  EVENT_LOCKED_AFTER_SALES: 'Ce champ ne peut plus être modifié après la première vente. Contactez le support.',
  EVENT_CANCEL_ADMIN_ONLY: 'Seule l’équipe YeYamo peut annuler un événement déjà en vente. Contactez le support.',
  EVENT_CAPACITY_BELOW_TICKET_QUANTITIES: 'La capacité ne peut pas être inférieure au total des billets mis en vente.',
  CAPACITY_REQUIRED: 'Indiquez le nombre de places.',
  EVENT_TITLE_INVALID: 'Le titre doit compter de 3 à 120 caractères.',
  EVENT_DESCRIPTION_TOO_LONG: 'La description ne peut pas dépasser 5 000 caractères.',
  EVENT_MEDIA_TOO_MANY: 'Cinq photos au maximum par événement.',
  EVENT_MEDIA_INVALID: 'Une des images ne peut pas être utilisée. Réessayez de l’ajouter.',
  EVENT_PLACE_INVALID: 'Ce lieu n’est pas disponible. Choisissez-en un autre.',
  /*
   * G2.3 (R27). Trois raisons distinctes, là où un seul code disait « Ce lieu
   * n’est pas disponible. Choisissez-en un autre. » — un conseil faux dans deux
   * cas sur trois, puisque la bonne action est de publier le lieu, pas d’en
   * changer. Chaque message dit CE QU’IL FAUT FAIRE.
   */
  EVENT_PLACE_NOT_OWNED:
    'Ce lieu appartient à un autre établissement. Choisissez l’un des vôtres.',
  EVENT_PLACE_NOT_PUBLISHED:
    'Ce lieu n’est pas encore publié. Publiez-le depuis vos lieux, puis revenez.',
  EVENT_PLACE_SUSPENDED:
    'Ce lieu est suspendu par la modération. Contactez le support avant de l’utiliser.',
  EVENT_PLACE_CONFLICT: 'Choisissez un lieu existant ou un nouveau lieu, pas les deux.',
  EVENT_PLACE_REQUIRED: 'Choisissez un lieu pour votre événement.',
  /*
   * H2 1.3. La date d'un brouillon repris, passée depuis.
   *
   * Le serveur refuse de publier un événement dont le début est passé
   * (`EventService:762`). C'est la bonne règle, mais son message partait tel
   * quel, sans accents, et ne disait pas quoi faire. Le parcours de création
   * ouvre désormais l'étape « Date et lieu » sur ce code.
   */
  EVENT_START_IN_PAST: 'La date de début est passée. Modifiez la date avant de publier.',
  EVENT_CLOSED: 'Cette activité est terminée.',
  EVENT_NOT_PARTNER_OWNED: 'Cet événement n’appartient pas à votre compte partenaire.',
  // Un appel interne entre services n'a pas abouti : l'ecriture a ete refusee,
  // donc rien n'a ete enregistre a moitie. Reessayer est la bonne reponse.
  DEPENDENCY_UNAVAILABLE: 'Service momentanément indisponible. Réessayez dans un instant.',

  // ---- booking-service : offres reservables (P5) ---------------------
  OFFER_TITLE_INVALID: 'Le titre doit compter de 3 à 120 caractères.',
  OFFER_DESCRIPTION_TOO_LONG: 'La description ne peut pas dépasser 5 000 caractères.',
  OFFER_MEDIA_INVALID: 'Une des images ne peut pas être utilisée. Réessayez de l’ajouter.',
  OFFER_MEDIA_TOO_MANY: 'Cinq photos au maximum par offre.',
  OFFER_PLACE_CONFLICT: 'Choisissez un lieu existant ou un nouveau lieu, pas les deux.',
  OFFER_PLACE_REQUIRED: 'Choisissez un lieu pour votre offre.',
  OFFER_PLACE_INVALID: 'Ce lieu n’est pas disponible. Choisissez-en un autre.',
  OFFER_PRICE_TOO_LOW: 'Un prix payant est d’au moins 100 FCFA.',
  OFFER_DEPOSIT_RATE_INVALID: 'L’acompte doit être compris entre 10 et 50 %.',
  OFFER_LATE_TOLERANCE_INVALID: 'La tolérance de retard est de 15 ou 30 minutes.',
  OFFER_PARTY_SIZE_INVALID: 'La taille de groupe va de 1 à 20 personnes.',
  OFFER_PUBLISH_REQUIREMENTS_MISSING: 'Ajoutez au moins un créneau à venir et une photo avant de publier.',
  OFFER_LOCKED_AFTER_BOOKINGS: 'Ce champ ne peut plus être modifié après la première réservation.',
  OFFER_FORBIDDEN: 'Cette offre appartient à un autre partenaire.',
  SLOT_RECURRENCE_TOO_LONG: 'La répétition ne peut pas dépasser 12 semaines.',
  SLOT_RECURRENCE_TOO_MANY: 'Au maximum 200 créneaux par envoi. Raccourcissez la période.',
  SLOT_RECURRENCE_INVALID: 'La période ou les heures de répétition sont invalides.',
  SLOT_CANCEL_ADMIN_ONLY: 'Ce créneau a des réservations : son annulation relève de l’assistance.',
  SLOT_CAPACITY_BELOW_RESERVED: 'La capacité ne peut pas descendre sous les places déjà réservées.',
  SLOT_PAST: 'Ce créneau est passé.',
  SLOT_FORBIDDEN: 'Ce créneau n’appartient pas à cette offre.',
  BOOKING_CANCELLATION_CLOSED: 'Cette réservation ne peut plus être annulée.',
  BOOKING_NO_SHOW_TOO_EARLY: 'Le délai de retard n’est pas encore écoulé.',
  BOOKING_ATTENDANCE_TOO_EARLY: 'La présence se marque à partir de deux heures avant le début.',
  BOOKING_ATTENDANCE_INVALID: 'Ce statut de présence n’existe pas.',
  BOOKING_PARTY_TOO_LARGE: 'Ce groupe dépasse la taille maximale acceptée par l’offre.',
  BOOKING_NOT_CONFIRMED: 'Le QR n’existe que pour une réservation confirmée.',
  TICKET_PRICE_TOO_LOW: 'Un billet payant coûte au moins 100 FCFA.',
  TICKET_CAPACITY_EXCEEDED: 'Le total des billets dépasse la capacité de votre événement.',
  FREE_TICKET_LIMIT_REACHED: 'Vous avez atteint le maximum de 10 billets gratuits pour cet événement.',
  STAFF_ACCOUNT_NOT_FOUND: 'Aucun compte YeYamo n’utilise cette adresse.',
  TICKET_SCAN_FORBIDDEN: 'Vous n’êtes pas autorisé à contrôler les billets de cet événement.',
  TICKET_TYPE_HAS_SALES: 'Ce type a déjà été vendu : désactivez-le pour arrêter sa vente.',
  TICKET_QUANTITY_BELOW_SOLD: 'La quantité ne peut pas descendre sous le nombre de billets déjà vendus.',
  TICKET_SALES_PERIOD_INVALID: 'La période de vente doit se terminer après son début et avant le début de l’événement.',
  STAFF_LOOKUP_RATE_LIMITED: 'Trop de recherches. Réessayez dans une heure.',
  STAFF_ROLE_FORBIDDEN: 'Vous ne pouvez accorder que le contrôle des billets.',
  PARTNER_NOT_ACTIVE: 'Ce compte professionnel n’est pas encore actif.',
  PARTNER_ACCESS_DENIED: 'Vous n’avez pas accès à cet espace professionnel.',
  PARTNER_USER_NOT_FOUND: 'Ce compte professionnel est introuvable.',

  // ---- moderation-trust-service --------------------------------------
  REPORT_ALREADY_OPEN: 'Votre signalement a déjà été transmis.',
  REPORT_NOT_FOUND: 'Ce signalement est introuvable.',
  REPORT_TARGET_NOT_FOUND: 'L’élément signalé est introuvable.',
  CLAIM_ALREADY_EXISTS: 'Cette revendication a déjà été envoyée.',
  CLAIM_NOT_FOUND: 'Cette revendication est introuvable.',
  CLAIM_NOT_OPEN: 'Cette revendication n’est plus en cours.',
  FLAG_NOT_FOUND: 'Cette action n\'est pas disponible.',
  REVIEWER_INACTIVE: 'Cette action n\'est pas disponible.',
  REVIEWER_NOT_FOUND: 'Cette action n\'est pas disponible.',
  REVIEWER_OUT_OF_SCOPE: 'Cette action n\'est pas disponible.',
  TRUST_FORBIDDEN: 'Cette action n\'est pas disponible.',

  // ---- notification-service ------------------------------------------
  POST_OWNER_UNAVAILABLE: 'L’auteur de cette publication n’est pas disponible.',
  REENGAGEMENT_DIGEST_CREATE_FAILED: 'Ce résumé n’a pas pu être préparé. Réessayez plus tard.',
  NEWSLETTER_DISPATCH_UNAVAILABLE: 'Cette action n\'est pas disponible.',
  INTERNAL_SERVICE_TOKEN_REQUIRED: 'Cette action n\'est pas disponible.',

  // ---- media-service -------------------------------------------------
  INVALID_STORAGE_KEY: 'Ce média est introuvable.',
  LEGACY_LOCAL_STORAGE_UNAVAILABLE: 'L’envoi de médias est momentanément indisponible. Réessayez dans quelques instants.',

  // ---- messaging-service ---------------------------------------------
  INVALID_PARTNER_ID: 'Ce partenaire n’est pas valide.',

  // ---- recommendation-service ----------------------------------------
  ADVENTURE_PLAN_NOT_FOUND: 'Ce programme est introuvable.',

  // ---- auth-service --------------------------------------------------
  DATA_CONFLICT: 'Ces informations sont déjà utilisées par un autre compte.',

  // ---- analytics-service ---------------------------------------------
  PARTNER_IDENTITY_UNAVAILABLE: 'Les statistiques sont momentanément indisponibles. Réessayez dans un instant.',

  // ---- campaign-service ----------------------------------------------
  CAMPAIGN_NOT_FOUND: 'Cette campagne est introuvable.',
  INVALID_PARTNER: 'Cette action du compte professionnel n\'a pas abouti.',
  ENTITY_NOT_FOUND: 'Cet élément est introuvable.',

  // ---- ingestion-service ---------------------------------------------
  IMPORT_NOT_FOUND: 'Cette action n\'est pas disponible.',

  // ---- admin-service -------------------------------------------------
  ADMIN_USER_NOT_FOUND: 'Cette action n\'est pas disponible.',
  FEATURE_FLAG_EXISTS: 'Cette action n\'est pas disponible.',
  FEATURE_FLAG_VERSION_CONFLICT: 'Cette action n\'est pas disponible.',
  INVALID_ADMIN_PERMISSION: 'Cette action n\'est pas disponible.',
  INVALID_ADMIN_SCOPE: 'Cette action n\'est pas disponible.',
  PARTNER_VALIDATION_NOT_FOUND: 'Cette action n\'est pas disponible.',
  PLACE_VALIDATION_NOT_FOUND: 'Cette action n\'est pas disponible.',
  SECRET_VALUE_REJECTED: 'Cette action n\'est pas disponible.',
  SETTING_NOT_ADMINISTRABLE: 'Cette action n\'est pas disponible.',
  SETTING_VERSION_CONFLICT: 'Cette action n\'est pas disponible.',

  // ---- security-hardening-starter ------------------------------------
  INTERNAL_UNAUTHORIZED: 'Cette action n\'est pas disponible.',
};

/**
 * Le `kind` que porte un code, quand il en impose un.
 *
 * <p>La classification par transport ({@link classify}) suffit presque
 * toujours. Elle se trompe pourtant sur un cas courant : un service qui
 * repond **200 ou 4xx** en annoncant qu'une dependance est tombee. Le
 * transport dit alors `client`, alors que la bonne categorie est
 * `service_unavailable` — c'est elle qui declenche l'invite « Reessayer »
 * des ecrans plutot qu'un message definitif.</p>
 *
 * <p>Fonction totale : tout code recoit un `kind`. Les suffixes sont
 * deliberement preferes a une table de 311 lignes, qui se desynchroniserait
 * au premier code ajoute cote serveur.</p>
 */
function kindForCode(code: string | undefined, transport: ApiErrorKind): ApiErrorKind {
  if (!code) return transport;
  // Une dependance indisponible, quel que soit le statut annonce.
  if (code.endsWith('_UNAVAILABLE') || code.endsWith('_NOT_CONFIGURED')) return 'service_unavailable';
  // Un depassement de temps cote serveur.
  if (code.endsWith('_TIMEOUT') || code === 'TIME_LIMITER_TIMEOUT') return 'timeout';
  // Une panne interne annoncee avec un statut 4xx.
  if (code === 'INTERNAL_ERROR' || code.endsWith('_FAILED')) return 'server';
  return transport;
}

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
 * La phrase d'un statut HTTP, dans la langue de l'application.
 *
 * <p>C1 S3. Les deux langues vivent dans `errors.http` des fichiers de langue, pas
 * ici : c'est le seul endroit de ce fichier ou l'anglais existe aussi. Si la cle
 * manque, `i18n.t()` rend la cle elle meme -- on retombe alors sur la table
 * francaise `defaults`, puis sur une phrase neutre, jamais sur un libelle anglais
 * du serveur.</p>
 */
function statusMessage(status: number): string {
  const key = `errors.http.${status}`;
  const translated = i18n.t(key);
  if (translated !== key) return translated;
  const fallbackKey = 'errors.http.fallback';
  const fallback = i18n.t(fallbackKey);
  return defaults[status] ?? (fallback !== fallbackKey ? fallback : 'La demande a échoué.');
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

/**
 * Le code que porte une requete refusee apres une deconnexion (C3 M6).
 *
 * <p>Repete ici plutot qu'importe de `client.ts` : ce module ne doit rien
 * importer du client, qui l'importe lui-meme. Les deux valeurs sont figees.</p>
 */
const SESSION_CLOSED = 'SESSION_CLOSED';

export function normalizeApiError(error: unknown): AppApiError {
  const normalized = object(error);
  if (!isAxiosError(error) && text(normalized?.message) && (normalized?.status !== undefined || normalized?.code !== undefined)) return error as AppApiError;
  if (!isAxiosError(error)) return { message: 'Une erreur inattendue est survenue.', kind: 'client' };
  // C3 M6. Une requete refusee parce que la session est fermee n'est NI une panne
  // reseau NI une erreur du serveur : rien n'est parti. Elle garde son code, de
  // sorte qu'un ecran encore monte au moment de la deconnexion puisse se taire au
  // lieu d'afficher « Verifiez votre connexion ».
  if (error.code === SESSION_CLOSED) {
    return { code: SESSION_CLOSED, message: 'Votre session est fermée.', kind: 'client' };
  }
  const status = error.response?.status;
  const body = object(error.response?.data);
  // C1 S3. `body.title` a ete RETIRE de cette chaine. Avec
  // `spring.mvc.problemdetails.enabled=true`, tout service renvoie un corps RFC 7807
  // dont `title` vaut « Bad Request » ou « Not Found ». Lu comme un code metier, il
  // produisait un code introuvable dans `serverMessages`, donc la phrase passe-partout
  // « Une erreur est survenue » pour TOUS les 400 et 404 -- et un avertissement
  // « code serveur sans traduction : Bad Request » qui envoyait chercher un code
  // metier qui n'existe pas. Un titre HTTP n'est pas un code metier.
  const code = text(body?.code) ?? text(body?.errorCode) ?? text(body?.scanResult);
  const correlationId = text(body?.correlationId) ?? header(error.response?.headers, 'x-correlation-id');
  const fallbackReason = header(error.response?.headers, FALLBACK_REASON_HEADER) ?? text(body?.reason);
  const transportKind = classify(status, error.code, error.message, fallbackReason);
  const kind = kindForCode(code, transportKind);

  const backendMessage = text(body?.message) ?? text(body?.detail);
  // Kept for development traces only. It is never shown: the backend speaks
  // English, and a raw sentence such as "This media was already uploaded" in
  // the middle of a French screen is exactly the defect B3 fixes.
  const safeBackendMessage = backendMessage && !unsafe.test(backendMessage) ? backendMessage : undefined;

  // C1 S3. Faute de code metier, le code devient `HTTP_<statut>` : stable, lisible
  // dans les traces, et traduit par statut. Il ne pretend pas etre un code metier,
  // donc il ne declenche plus l'avertissement de traduction manquante.
  const statusCode = status ? `HTTP_${status}` : undefined;
  const effectiveCode = code
    ?? (kind === 'service_unavailable' ? 'SERVICE_UNAVAILABLE' : statusCode);
  const translation = effectiveCode
    ? (serverMessages as Record<string, string | undefined>)[effectiveCode]
    : undefined;

  // Un code METIER que le mobile ne connait pas : phrase generique, et le code lui
  // meme journalise en developpement seulement, pour qu'il soit traduit.
  if (__DEV__ && code && !translation) {
    console.warn(`[YEYAMO_ERROR] Code serveur sans traduction : ${code}`);
  }
  // Une erreur sans code metier : le statut, la methode et le chemin suffisent a
  // la retrouver cote serveur. Ni jeton, ni parametre de requete, ni corps.
  if (__DEV__ && !code && status) {
    console.info('HTTP_ERROR', JSON.stringify({
      status,
      method: error.config?.method?.toUpperCase(),
      path: (error.config?.url ?? '').split('?')[0],
    }));
  }

  const message =
    translation
    ?? (code ? UNKNOWN_CODE_MESSAGE : undefined)
    ?? (status ? statusMessage(status) : undefined)
    ?? kindMessages[kind]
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
    accountDeletion: pendingDeletion(effectiveCode, body),
    deletionAttemptsLeft: effectiveCode === 'DELETION_CODE_INVALID' && typeof body?.attemptsLeft === 'number'
      ? body.attemptsLeft
      : undefined,
    missingDocuments: missingDocuments(effectiveCode, body),
    lockedFields: detailList(body, 'fields', effectiveCode === 'EVENT_LOCKED_AFTER_SALES'),
    invalidMediaIds: detailList(body, 'mediaIds', effectiveCode === 'EVENT_MEDIA_INVALID'),
    missingRequirements: detailList(body, 'missing',
      effectiveCode === 'EVENT_PUBLISH_REQUIREMENTS_MISSING'),
  };
}

/**
 * Une liste de chaines portee par `details`, pour les erreurs qui en nomment une.
 *
 * <p>Les services renvoient `{code, message, details: {...}}` : `details.fields`
 * pour un champ verrouille, `details.mediaIds` pour une image refusee,
 * `details.missing` pour ce qui manque avant publication. Sans cette lecture,
 * l'ecran saurait qu'il a echoue sans savoir ou pointer.</p>
 */
function detailList(body: JsonObject | undefined, key: string, wanted: boolean): string[] | undefined {
  if (!wanted) return undefined;
  const details = object(body?.details);
  const values = details?.[key];
  if (!Array.isArray(values)) return undefined;
  const strings = values.filter((item): item is string => typeof item === 'string');
  return strings.length ? strings : undefined;
}

/**
 * Les pieces manquantes d'un 422 PARTNER_DOCUMENTS_MISSING, telles que le
 * serveur les nomme : {@code OWNER_IDENTITY} ou
 * {@code OWNER_IDENTITY:NATIONAL_ID_CARD:BACK}.
 */
function missingDocuments(code: string | undefined, body?: JsonObject): string[] | undefined {
  if (code !== 'PARTNER_DOCUMENTS_MISSING') return undefined;
  const details = object(body?.details);
  const missing = details?.missing;
  if (!Array.isArray(missing)) return undefined;
  const values = missing.filter((item): item is string => typeof item === 'string');
  return values.length ? values : undefined;
}

/**
 * Les deux champs supplementaires d'un 403 ACCOUNT_PENDING_DELETION.
 *
 * <p>Rend {@code undefined} pour toute autre erreur, et aussi quand le jeton
 * manque : un panneau de reactivation sans jeton serait un bouton qui echoue a
 * coup sur.</p>
 */
function pendingDeletion(code: string | undefined, body?: JsonObject): AppApiError['accountDeletion'] {
  if (code !== 'ACCOUNT_PENDING_DELETION') return undefined;
  const token = text(body?.reactivationToken);
  if (!token) return undefined;
  return { scheduledDeletionAt: text(body?.scheduledDeletionAt) ?? null, reactivationToken: token };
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
