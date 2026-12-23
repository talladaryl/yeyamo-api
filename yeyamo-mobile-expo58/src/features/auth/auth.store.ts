import { create } from 'zustand';
import type { AuthUser } from './types';
import { resetActivityThrottle } from '@/features/interests/interests.api';
import { forgetCreationGrant } from '@/features/partner-dashboard/creation-access';

export type SessionMode = 'backend' | 'demo-user' | 'demo-partner';

interface AuthState {
  user: AuthUser | null;
  token: string | null;
  sessionMode: SessionMode | null;
  isAuthenticated: boolean;
  isHydrated: boolean;
  // Actions
  setAuth: (user: AuthUser, token: string, sessionMode?: SessionMode) => void;
  updateUser: (patch: Partial<AuthUser>) => void;
  clearAuth: () => void;
  setHydrated: (value: boolean) => void;
}

export const useAuthStore = create<AuthState>((set) => ({
  user: null,
  token: null,
  sessionMode: null,
  isAuthenticated: false,
  isHydrated: false,

  setAuth: (user, token, sessionMode = 'backend') =>
    set({ user, token, sessionMode, isAuthenticated: true }),

  updateUser: (patch) => set((state) => state.user ? { user: { ...state.user, ...patch } } : state),

  clearAuth: () => {
    // CP 2.2. Le droit de creer accorde a cette session s'oublie avec elle.
    forgetCreationGrant();
    // T2-A 7.3. L'anti-rebond de l'activite aussi : sans cela, un second compte
    // connecte dans la minute n'enverrait aucune activite pour lui.
    resetActivityThrottle();
    set({ user: null, token: null, sessionMode: null, isAuthenticated: false });
  },

  setHydrated: (value) => set({ isHydrated: value }),
}));

export function isDemoSession(): boolean {
  return useAuthStore.getState().sessionMode?.startsWith('demo-') ?? false;
}
