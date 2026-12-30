import { normalizeLoginIdentifier } from '@/features/auth/phone';
import { useCountryStore } from '@/features/country/country.store';
import { apiDelete, apiGet, apiPost, apiPut } from '@/services/api/client';
import type {
  AuthApiUser,
  AuthResponse,
  EmailVerificationResponse,
  LoginCredentials,
  PasswordResetCredentials,
  RegisterCredentials,
  SocialLoginCredentials,
  VerifyCodeCredentials,
} from './types';

export const authApi = {
  /**
   * La connexion. L'identifiant est mis au format E.164 quand c'est un numéro.
   *
   * <p>Ici, et non dans l'écran : tout appelant de `authApi.login` en bénéficie.
   * L'indicatif vient du magasin de pays, lu hors React — s'il n'est pas encore
   * résolu, le numéro part tel quel, c'est-à-dire exactement comme avant.</p>
   */
  login: (credentials: LoginCredentials, turnstileToken?: string) =>
    apiPost<AuthResponse>('/auth/login', {
      identifier: normalizeLoginIdentifier(
        credentials.email,
        useCountryStore.getState().countryConfiguration?.callingCode,
      ),
      password: credentials.password,
      turnstileToken: turnstileToken ?? undefined,
    }),

  register: (credentials: RegisterCredentials, turnstileToken?: string) =>
    apiPost<AuthResponse>('/auth/register', {
      email: credentials.email.trim() || null,
      phone: credentials.phone || null,
      password: credentials.password,
      displayName: credentials.display_name,
      turnstileToken: turnstileToken ?? undefined,
      countryCode: credentials.countryCode,
      cityId: credentials.cityId ?? null,
      preferredLanguageCode: credentials.preferredLanguageCode ?? null,
      timezone: credentials.timezone ?? null,
      accountType: credentials.accountType ?? 'EXPLORER',
    }),

  logout: () => apiPost<void>('/auth/logout'),

  me: () => apiGet<AuthApiUser>('/auth/me'),

  refresh: (refreshToken: string) =>
    apiPost<AuthResponse>('/auth/refresh', { refreshToken }),

  requestEmailVerification: (email: string, turnstileToken?: string) =>
    apiPost<{ message: string }>('/auth/email/verification/request', { email, turnstileToken: turnstileToken ?? undefined }),

  confirmEmailVerification: (credentials: VerifyCodeCredentials) =>
    apiPost<EmailVerificationResponse>('/auth/email/verification/confirm', {
      email: credentials.email,
      otp: credentials.code,
    }),

  forgotPassword: (email: string, turnstileToken?: string) =>
    apiPost<{ message: string }>('/auth/password/forgot', { email, turnstileToken: turnstileToken ?? undefined }),

  resetPassword: (credentials: PasswordResetCredentials) =>
    apiPost<{ message: string }>('/auth/password/reset', {
      email: credentials.email,
      otp: credentials.code,
      newPassword: credentials.newPassword,
    }),

  socialLogin: (credentials: SocialLoginCredentials) =>
    apiPost<AuthResponse>(`/auth/oauth/${credentials.provider}`, {
      idToken: credentials.token,
      accountType: credentials.accountType ?? 'EXPLORER',
    }),

  oauthGoogle: (idToken: string) =>
    apiPost<AuthResponse>('/auth/oauth/google', { idToken }),

  changePassword: (currentPassword: string, newPassword: string) =>
    apiPut<void>('/auth/password', { currentPassword, newPassword }),

  deactivateAccount: (currentPassword: string) =>
    apiPost<void>('/auth/account/deactivate', { currentPassword }),

  sessions: () => apiGet<AuthSession[]>('/auth/sessions'),

  revokeSession: (sessionId: string | number) =>
    apiDelete<void>(`/auth/sessions/${encodeURIComponent(String(sessionId))}`),
};

/** The API does not provide device, IP or geographic metadata for a session. */
export interface AuthSession {
  /**
   * T2-A 5. L'identifiant de session est un NOMBRE, pas une chaîne.
   *
   * <p>`SessionResponse.id` d'auth-service est un `Long` — la clé de
   * `refresh_tokens`, déclarée `BIGINT` depuis V1 — donc le JSON porte
   * `"id": 1234`. Ce type annonçait `string`, et l'écran Sécurité appelait
   * `session.id.slice(0, 8)` : `Number.prototype.slice` n'existe pas, d'où
   * « TypeError: undefined is not a function » à chaque ouverture de l'écran
   * avec un compte serveur. TypeScript ne pouvait rien voir : il ne vérifie pas
   * ce qui arrive sur le réseau.</p>
   *
   * <p>Le type dit désormais la vérité, et `sessionLabel` ci-dessous sait
   * traiter les deux formes.</p>
   */
  id: string | number;
  expiresAt: string | null;
  revokedAt: string | null;
  active: boolean;
}

/**
 * Un libellé court et lisible pour une session (T2-A 5).
 *
 * <p>Un identifiant numérique s'affiche en entier — il est déjà court et le
 * tronquer en ferait un autre nombre. Un identifiant textuel, lui, est tronqué
 * comme avant.</p>
 */
export function sessionLabel(id: AuthSession['id']): string {
  if (typeof id === 'number') return String(id);
  const text = String(id ?? '').trim();
  if (!text) return '—';
  return text.length > 8 ? text.slice(0, 8) : text;
}
