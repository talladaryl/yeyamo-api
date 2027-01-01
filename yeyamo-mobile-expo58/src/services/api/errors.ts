import { formatAmount } from '@/features/language/format';
import fr from '@/i18n/locales/fr.json';
import { isAxiosError } from 'axios';
import type { ApiErrorKind, AppApiError } from '@/types/api.types';
import type { ServerErrorCode } from './server-error-codes';
import { i18n } from '@/i18n';

type JsonObject = Record<string, unknown>;
const unsafe = /(?:stacktrace|sql|hibernate|postgres|kafka|jdbc|constraint \[|relation .* does not exist|org\.|java\.)/i;

/** Diagnostic header the Gateway sets on every fallback (FallbackController). */
const FALLBACK_REASON_HEADER = 'x-gateway-fallback-reason';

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

// Vérification statique du contrat complet, sans recopier les textes dans le client.
type ErrorDictionary = Record<TranslatedErrorCode, string>;
const serverMessages: ErrorDictionary = fr.errors.server;

function businessMessage(code: string): string | undefined {
  if (typeof code !== 'string') return undefined;
  const key = code.startsWith('AGGREGATOR_') && !Object.prototype.hasOwnProperty.call(serverMessages, code)
    ? 'AGGREGATOR_ERROR' : code;
  return Object.prototype.hasOwnProperty.call(serverMessages, key) ? i18n.t(`errors.server.${key}`, key === 'OFFER_PRICE_TOO_LOW' || key === 'TICKET_PRICE_TOO_LOW' ? { minimum: formatAmount(100) } : undefined) : undefined;
}

function localizedMessage(code?: string, status?: number, kind?: ApiErrorKind): string {
  if (code === SESSION_CLOSED) return i18n.t('errors.transport.closed');
  if (code && code !== `HTTP_${status}`) return businessMessage(code) ?? i18n.t('errors.transport.unknown');
  if (status) return statusMessage(status);
  if (kind === 'network') return i18n.t('errors.transport.network');
  if (kind === 'timeout') return statusMessage(504);
  if (kind === 'service_unavailable') return statusMessage(503);
  if (kind === 'server') return statusMessage(500);
  return i18n.t('errors.transport.unexpected');
}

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

/** Repli HTTP traduit, puis sur une phrase neutre, jamais sur un libelle anglais
 * du serveur.</p>
 */
function statusMessage(status: number): string {
  const key = `errors.http.${status}`;
  const translated = i18n.t(key);
  if (translated !== key) return translated;
  return i18n.t('errors.http.fallback');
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
  if (!isAxiosError(error) && normalized && (normalized.status !== undefined || normalized.code !== undefined || normalized.kind !== undefined)) {
    const previous = error as AppApiError;
    return { ...previous, message: localizedMessage(previous.code, previous.status, previous.kind) };
  }
  if (!isAxiosError(error)) return { message: i18n.t('errors.transport.unexpected'), kind: 'client' };
  // C3 M6. Une requete refusee parce que la session est fermee n'est NI une panne
  // reseau NI une erreur du serveur : rien n'est parti. Elle garde son code, de
  // sorte qu'un ecran encore monte au moment de la deconnexion puisse se taire au
  // lieu d'afficher « Verifiez votre connexion ».
  if (error.code === SESSION_CLOSED) {
    return { code: SESSION_CLOSED, message: i18n.t('errors.transport.closed'), kind: 'client' };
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
    ? businessMessage(effectiveCode)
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

  const message = translation ?? localizedMessage(effectiveCode, status, kind);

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
  return normalizeApiError(error).message;
}

/** True when the failure is a service being down rather than a bad request. */
export function isServiceUnavailable(error: unknown): boolean {
  return normalizeApiError(error).kind === 'service_unavailable';
}
