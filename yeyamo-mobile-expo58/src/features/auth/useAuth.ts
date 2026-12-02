import { useState } from 'react';
import { isAxiosError } from 'axios';
import { useAuthStore } from './auth.store';
import { authService } from './auth.service';
import { authApi } from './auth.api';
import type { 
  LoginCredentials, 
  RegisterCredentials, 
  VerifyCodeCredentials,
  ForgotPasswordCredentials,
  SocialLoginCredentials
} from './types';

function authErrorMessage(error: unknown, fallback: string): string {
  // API errors are normalized by the shared Axios client before reaching this
  // hook, so they are no longer AxiosError instances at this point.
  if (typeof error === 'object' && error !== null && 'message' in error) {
    const message = (error as { message?: unknown }).message;
    if (typeof message === 'string' && message.trim()) return message.trim();
  }
  if (isAxiosError<{ message?: string }>(error)) {
    if (error.response?.data?.message) return error.response.data.message;
    if (error.code === 'ECONNABORTED') return 'Le serveur met trop de temps à répondre.';
    if (!error.response) return 'Impossible de joindre le serveur.';
  }
  return error instanceof Error ? error.message : fallback;
}

export function useAuth() {
  const { user, isAuthenticated, isHydrated } = useAuthStore();
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function login(credentials: LoginCredentials, turnstileToken?: string) {
    setIsLoading(true);
    setError(null);
    try {
      await authService.login(credentials, turnstileToken);
    } catch (err: unknown) {
      setError(authErrorMessage(err, 'Connexion impossible. Réessayez.'));
      throw err;
    } finally {
      setIsLoading(false);
    }
  }

  async function register(credentials: RegisterCredentials, turnstileToken?: string) {
    setIsLoading(true);
    setError(null);
    try {
      await authService.register(credentials, turnstileToken);
    } catch (err: unknown) {
      setError(authErrorMessage(err, 'Inscription impossible. Réessayez.'));
      throw err;
    } finally {
      setIsLoading(false);
    }
  }

  async function loginDemo(kind: 'user' | 'partner') {
    setIsLoading(true);
    setError(null);
    try {
      await authService.loginDemo(kind);
    } catch (err: unknown) {
      const msg = err instanceof Error ? err.message : 'Impossible de lancer le mode démo.';
      setError(msg);
      throw err;
    } finally {
      setIsLoading(false);
    }
  }

  async function verifyCode(credentials: VerifyCodeCredentials) {
    setIsLoading(true);
    setError(null);
    try {
      const email = credentials.email ?? useAuthStore.getState().user?.email;
      if (!email) throw new Error("L'adresse email est requise pour vérifier le code.");
      return await authService.verifyEmail({ code: credentials.code, email });
    } catch (err: unknown) {
      setError(authErrorMessage(err, 'Vérification impossible. Réessayez.'));
      throw err;
    } finally {
      setIsLoading(false);
    }
  }

  async function forgotPassword(credentials: ForgotPasswordCredentials, turnstileToken?: string) {
    setIsLoading(true);
    setError(null);
    try {
      await authApi.forgotPassword(credentials.email, turnstileToken);
    } catch (err: unknown) {
      const msg =
        err instanceof Error ? err.message : 'Failed to send reset code. Please try again.';
      setError(msg);
      throw err;
    } finally {
      setIsLoading(false);
    }
  }

  async function socialLogin(credentials: SocialLoginCredentials) {
    setIsLoading(true);
    setError(null);
    try {
      await authService.socialLogin(credentials);
    } catch (err: unknown) {
      const msg =
        err instanceof Error ? err.message : 'Social login failed. Please try again.';
      setError(msg);
      throw err;
    } finally {
      setIsLoading(false);
    }
  }

  async function googleLogin(idToken?: string): Promise<boolean> {
    setIsLoading(true);
    setError(null);
    try {
      if (!idToken) throw new Error('Le jeton Google est absent.');
      await authService.googleLogin(idToken);
      return true;
    } catch (err: unknown) {
      setError(authErrorMessage(err, 'Connexion Google impossible. Réessayez.'));
      return false;
    } finally {
      setIsLoading(false);
    }
  }

  async function logout() {
    await authService.logout();
  }

  return { 
    user, 
    isAuthenticated, 
    isHydrated, 
    isLoading, 
    error, 
    login, 
    loginDemo,
    register, 
    verifyCode,
    forgotPassword,
    socialLogin,
    googleLogin,
    logout 
  };
}
