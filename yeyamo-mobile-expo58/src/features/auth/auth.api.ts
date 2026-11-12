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
  login: (credentials: LoginCredentials, turnstileToken?: string) =>
    apiPost<AuthResponse>('/auth/login', {
      identifier: credentials.email.trim(),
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

  revokeSession: (sessionId: string) => apiDelete<void>(`/auth/sessions/${sessionId}`),
};

/** The API does not provide device, IP or geographic metadata for a session. */
export interface AuthSession {
  id: string;
  expiresAt: string | null;
  revokedAt: string | null;
  active: boolean;
}
