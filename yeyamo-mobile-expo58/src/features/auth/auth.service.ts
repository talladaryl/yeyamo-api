import { secureStore } from '@/services/storage/secure-store';
import { reverbClient } from '@/services/socket/reverb.client';
import { MOCK_PARTNER_USER, MOCK_TOKEN, MOCK_USER } from '@/features/mock/mockData';
import { useAuthStore, type SessionMode } from './auth.store';
import { authApi } from './auth.api';
import type { AuthApiUser, AuthUser, LoginCredentials, RegisterCredentials, SocialLoginCredentials } from './types';
import { useInterestsStore } from '@/features/interests/interests.store';
import { useCountryStore } from '@/features/country/country.store';
import { invalidatePendingRefresh, markSessionClosed, registerTokenRefreshedHandler, resetUnauthenticatedSessionHandler, type SessionLogoutReason } from '@/services/api/client';
import { synchronizePushToken, unregisterCurrentPushToken } from '@/features/notifications/push.service';
import { isDemoAllowed } from '@/config/env';
import NetInfo from '@react-native-community/netinfo';
import { interestsApi } from '@/features/interests/interests.api';
import { completePartnerRegistration } from '@/features/partner/partner-registration-draft';
import { queryClient } from '@/services/query/query-client';
import { accountDeletionApi } from './account-deletion.api';
import { syncLanguageAfterSignIn } from '@/features/language/language.sync';

function toAuthUser(user: AuthApiUser, displayName?: string): AuthUser {
  // Le repli etait `identifier.split('@')[0]`, qui affichait un fragment de
  // l'adresse e-mail. Le nom vient du formulaire quand il est connu, sinon du
  // meme libelle neutre que celui pose par user-service.
  const name = displayName?.trim() || 'Explorateur';
  return {
    id: user.id,
    username: name.toLowerCase().replace(/[^a-z0-9_]+/g, '_'),
    display_name: name,
    email: user.email ?? '',
    phone: user.phone,
    avatar_url: null,
    city: '',
    email_verified: Boolean(user.emailVerifiedAt),
    phone_verified: null,
    is_certified: false,
    verification_status: null,
    badge_type: null,
    // An email-verification timestamp never proves public certification.
    is_verified: false,
    user_type: user.accountType === 'PARTNER' || user.roles.includes('PARTNER') ? 'partner' : 'user',
    created_at: user.createdAt,
  };
}

function isEligibleApiUser(user: AuthApiUser): boolean {
  return user.status === 'ACTIVE' && (!user.email || Boolean(user.emailVerifiedAt));
}

function isEligibleCachedUser(user: AuthUser): boolean {
  return !user.email || user.email_verified;
}

async function persistSession(response: {
  accessToken: string | null;
  refreshToken: string | null;
  user: AuthApiUser;
}, displayName?: string): Promise<void> {
  invalidatePendingRefresh();
  if (!response.accessToken || !response.refreshToken || !isEligibleApiUser(response.user)) {
    throw new Error('SESSION_TOKENS_MISSING');
  }
  const user = toAuthUser(response.user, displayName);
  await Promise.all([
    secureStore.set(secureStore.KEYS.AUTH_TOKEN, response.accessToken),
    secureStore.set(secureStore.KEYS.REFRESH_TOKEN, response.refreshToken),
    secureStore.set(secureStore.KEYS.USER_ID, String(user.id)),
    secureStore.set(secureStore.KEYS.AUTH_USER, JSON.stringify(user)),
    secureStore.set(secureStore.KEYS.SESSION_MODE, 'backend'),
  ]);
  useAuthStore.getState().setAuth(user, response.accessToken, 'backend');
  resetUnauthenticatedSessionHandler();
  reverbClient.connect(response.accessToken);
  void synchronizePushToken();
  /*
   * T1, regles 3 et 4. La langue est reconciliee ICI, dans l'unique entonnoir
   * par lequel passent la connexion ET l'inscription. `void` : elle ne doit ni
   * retarder ni faire echouer l'ouverture de session.
   */
  void syncLanguageAfterSignIn();
  void interestsApi.activity(true).catch(() => undefined);
  if (response.user.accountType === 'PARTNER' && response.user.email) {
    try { await completePartnerRegistration(response.user.email); } catch { }
  }
}

registerTokenRefreshedHandler((accessToken) => {
  const state = useAuthStore.getState();
  if (state.user) state.setAuth(state.user, accessToken, state.sessionMode ?? 'backend');
  reverbClient.connect(accessToken);
});

async function persistDemoSession(mode: Exclude<SessionMode, 'backend'>): Promise<void> {
  const user = mode === 'demo-partner' ? MOCK_PARTNER_USER : MOCK_USER;
  await Promise.all([
    secureStore.set(secureStore.KEYS.AUTH_TOKEN, MOCK_TOKEN),
    secureStore.remove(secureStore.KEYS.REFRESH_TOKEN),
    secureStore.set(secureStore.KEYS.USER_ID, String(user.id)),
    secureStore.set(secureStore.KEYS.SESSION_MODE, mode),
  ]);
  reverbClient.disconnect();
  useAuthStore.getState().setAuth(user, MOCK_TOKEN, mode);
}

export const authService = {
  /**
   * Called once on app boot — restores session from SecureStore.
   */
  async hydrate(): Promise<void> {
    if (__DEV__) console.info('SESSION_BOOTSTRAP_START');
    try {
      const [token, refreshToken, cachedUserJson] = await Promise.all([
        secureStore.get(secureStore.KEYS.AUTH_TOKEN),
        secureStore.get(secureStore.KEYS.REFRESH_TOKEN),
        secureStore.get(secureStore.KEYS.AUTH_USER),
      ]);
      if (token) {
        if (__DEV__) console.info('SESSION_CREDENTIAL_FOUND');
        const storedMode = await secureStore.get(secureStore.KEYS.SESSION_MODE);
        if (storedMode === 'demo-user' || storedMode === 'demo-partner') {
          // Une session de demonstration enregistree avant une mise a jour ne
          // doit pas ressusciter dans un build de sortie. `preview` compris :
          // c'est la que l'ancienne garde laissait passer.
          if (!isDemoAllowed()) {
            await secureStore.clearAuthSession();
            useAuthStore.getState().clearAuth();
            return;
          }
          const mockUser = storedMode === 'demo-partner' ? MOCK_PARTNER_USER : MOCK_USER;
          useAuthStore.getState().setAuth(mockUser, MOCK_TOKEN, storedMode);
          return;
        }

        let cachedUser: AuthUser | null = null;
        try { cachedUser = cachedUserJson ? JSON.parse(cachedUserJson) as AuthUser : null; } catch { cachedUser = null; }
        const network = await NetInfo.fetch();
        if (network.isConnected === false && cachedUser && refreshToken && isEligibleCachedUser(cachedUser)) {
          useAuthStore.getState().setAuth(cachedUser, token, 'backend');
          resetUnauthenticatedSessionHandler();
          if (__DEV__) console.info('SESSION_OFFLINE_RESTORE');
          return;
        }
        const apiUser = await authApi.me();
        if (!isEligibleApiUser(apiUser)) {
          await secureStore.clearAuthSession();
          useAuthStore.getState().clearAuth();
          return;
        }
        const user = toAuthUser(apiUser);
        useAuthStore.getState().setAuth(user, token, 'backend');
        await secureStore.set(secureStore.KEYS.AUTH_USER, JSON.stringify(user));
        resetUnauthenticatedSessionHandler();
        await secureStore.set(secureStore.KEYS.SESSION_MODE, 'backend');
        reverbClient.connect(token);
        void synchronizePushToken();
        if (apiUser.accountType === 'PARTNER' && apiUser.email) {
          try { await completePartnerRegistration(apiUser.email); } catch { }
        }
        if (__DEV__) console.info('SESSION_RESTORE_SUCCESS');
      } else {
        if (__DEV__) console.info('SESSION_CREDENTIAL_NOT_FOUND');
      }
    } catch (error: unknown) {
      const status = typeof error === 'object' && error !== null && 'status' in error
        ? Number(error.status)
        : undefined;
      if (status === 401 || status === 403) {
        if (__DEV__) console.info('SESSION_INVALID');
        await secureStore.clearAuthSession();
        useAuthStore.getState().clearAuth();
      } else {
        const [token, refreshToken, cachedUserJson] = await Promise.all([
          secureStore.get(secureStore.KEYS.AUTH_TOKEN), secureStore.get(secureStore.KEYS.REFRESH_TOKEN), secureStore.get(secureStore.KEYS.AUTH_USER),
        ]);
        if (token && refreshToken && cachedUserJson) {
          try {
            const cachedUser = JSON.parse(cachedUserJson) as AuthUser;
            if (!isEligibleCachedUser(cachedUser)) {
              await secureStore.clearAuthSession();
              useAuthStore.getState().clearAuth();
              return;
            }
            useAuthStore.getState().setAuth(cachedUser, token, 'backend');
            resetUnauthenticatedSessionHandler();
            if (__DEV__) console.info('SESSION_OFFLINE_RESTORE');
          } catch { /* An unreadable identity cannot establish an offline session. */ }
        }
      }
    } finally {
      useAuthStore.getState().setHydrated(true);
    }
  },

  async login(credentials: LoginCredentials, turnstileToken?: string): Promise<void> {
    await persistSession(await authApi.login(credentials, turnstileToken));
  },

  async register(credentials: RegisterCredentials, turnstileToken?: string): Promise<void> {
    const response = await authApi.register(credentials, turnstileToken);
    if (response.verificationRequired) {
      await secureStore.clearAuthSession();
      useAuthStore.getState().clearAuth();
      return;
    }
    await persistSession(response, credentials.display_name);
  },

  async verifyEmail(credentials: { code: string; email: string }): Promise<boolean> {
    const response = await authApi.confirmEmailVerification(credentials);
    if (!response.authenticated) return false;
    await persistSession(response);
    return true;
  },

  async socialLogin(credentials: SocialLoginCredentials): Promise<void> {
    await persistSession(await authApi.socialLogin(credentials));
  },

  async googleLogin(idToken: string): Promise<void> {
    await persistSession(await authApi.oauthGoogle(idToken));
  },

  /**
   * Annule une suppression en cours et ouvre la session.
   *
   * <p>Le jeton a usage unique vient du corps du 403 renvoye par la connexion :
   * la personne a deja prouve qu'elle connait son mot de passe, on ne le lui
   * redemande pas. La reponse a la meme forme qu'une connexion, donc la
   * session est posee par le meme chemin -- jeton, profil, socket et jeton de
   * notification compris.</p>
   */
  async reactivateAccount(reactivationToken: string): Promise<void> {
    await persistSession(await accountDeletionApi.reactivate(reactivationToken));
  },

  async loginDemo(kind: 'user' | 'partner'): Promise<void> {
    if (!isDemoAllowed()) throw new Error('DEMO_DISABLED_IN_PRODUCTION');
    const mode = kind === 'partner' ? 'demo-partner' : 'demo-user';
    await persistDemoSession(mode);
    if (__DEV__) console.info('DEMO_SESSION_STARTED', mode);
  },

  async logout(): Promise<void> {
    if (useAuthStore.getState().sessionMode?.startsWith('demo-')) {
      await this.clearLocalSession();
      return;
    }

    try {
      try { await unregisterCurrentPushToken(); } catch { /* best-effort */ }
      await authApi.logout();
    } catch {
      // Best-effort — clear local state regardless
    } finally {
      await this.clearLocalSession();
    }
  },

  /**
   * Clears protected data only after an explicit server-side account action.
   *
   * <p>C1 S1 : la raison est desormais obligatoire dans la trace. Pendant le test
   * ferme, « SESSION_LOGOUT » seul ne disait pas si la personne s'etait deconnectee
   * ou si l'application venait de decider a sa place. `USER_ACTION` par defaut,
   * parce que c'est le seul cas ou l'appelant n'a rien d'autre a dire.</p>
   */
  async clearLocalSession(reason: SessionLogoutReason = 'USER_ACTION'): Promise<void> {
    if (__DEV__) console.info('SESSION_LOGOUT', JSON.stringify({ reason }));
    // ── C3 M6. L'ORDRE compte, et c'est tout l'objet de ce bloc ──────────────
    //
    // Daryl a vu partir, APRES une deconnexion volontaire, `/posts/me`,
    // `/discovery/trending` cinq fois et `/users/social/stats`, toutes en 401.
    // `queryClient.clear()` etait bien appele, mais en dernier et sans rien
    // annuler : il vide le cache, il n'arrete pas ce qui est en vol, et les
    // ecrans encore montes relancent leurs requetes au rendu suivant -- a ce
    // moment-la le jeton n'existe plus.
    //
    // 1. Fermer la porte, AVANT tout le reste : plus aucune requete
    //    authentifiee ne peut partir, meme emise par un rendu qui suit.
    markSessionClosed();
    // 2. Annuler ce qui est en vol. `cancelQueries` sans filtre les prend
    //    toutes ; les resultats qui reviendraient quand meme sont ecartes.
    try { await queryClient.cancelQueries(); } catch { /* rien a annuler */ }
    // 3. Arreter les rafraichissements periodiques, avant de vider.
    queryClient.getQueryCache().clear();
    // 4. Le reste, comme avant.
    invalidatePendingRefresh();
    reverbClient.disconnect();
    await secureStore.clearAuthSession();
    useAuthStore.getState().clearAuth();
    useInterestsStore.getState().reset();
    // Le pays reste : c'est une preference d'appareil, pas une donnee de
    // compte, et la reinitialiser renverrait la personne sur l'amorcage pays
    // alors qu'elle vient seulement de se deconnecter.
    await useCountryStore.getState().reset();
    // Le vidage complet du cache, et non le retrait des quelques cles que
    // _layout.tsx enumere au changement d'utilisateur. Apres une suppression
    // de compte, aucune reponse ne doit survivre : ni le Feed, ni les
    // messages, ni les oeuvres, ni la culture, ni le jeu. Une cle oubliee
    // dans une liste, c'est un contenu de l'ancien compte qui reapparait au
    // premier rendu du suivant.
    queryClient.clear();
  },
};
