import { create } from 'zustand';
import { interestsApi } from './interests.api';
import { secureStore } from '@/services/storage/secure-store';
import { useAuthStore } from '@/features/auth/auth.store';

type InterestState = {
  selectedInterestIds: string[];
  hasCompletedInterestSelection: boolean;
  isHydrated: boolean;
  isServerResolved: boolean;
  /**
   * La resolution a definitivement echoue, apres les trois essais.
   *
   * <p>Distinct de `isServerResolved` a dessein. Avant C1, l'echec passait par
   * `markResolutionUnavailable()`, qui posait `hasCompletedInterestSelection: true`
   * -- autrement dit l'application decidait que l'utilisateur avait deja choisi ses
   * centres d'interet parce que le serveur n'avait pas repondu, et l'envoyait au fil.
   * C'est le defaut n.3 signale par Daryl. Un echec doit mener a un ecran d'erreur,
   * jamais a une conclusion sur les donnees.</p>
   */
  resolutionFailed: boolean;
  hydrate: () => Promise<void>;
  syncFromServer: (viewerId: string) => Promise<void>;
  /** Trois essais a 1 s, 2 s puis 4 s, puis `resolutionFailed`. */
  resolveFromServer: (viewerId: string) => Promise<void>;
  toggleInterest: (interestId: string) => void;
  setSelectedInterests: (interestIds: string[]) => void;
  saveInterests: (completeOnboarding?: boolean) => Promise<void>;
  /** Session de demonstration : il n'y a aucun serveur a interroger. */
  markLocalSessionResolved: () => void;
  reset: () => void;
};

const RETRY_DELAYS_MS = [1_000, 2_000, 4_000] as const;

const wait = (ms: number) => new Promise<void>((resolve) => { setTimeout(resolve, ms); });

export const useInterestsStore = create<InterestState>((set, get) => ({
  selectedInterestIds: [], hasCompletedInterestSelection: false, isHydrated: false, isServerResolved: false,
  resolutionFailed: false,
  hydrate: async () => set({ isHydrated: true }),
  syncFromServer: async (viewerId) => {
    try {
      const profile = await interestsApi.get();
      set({ selectedInterestIds: profile.interestCodes ?? [], hasCompletedInterestSelection: profile.interestsOnboardingCompleted, isHydrated: true, isServerResolved: true, resolutionFailed: false });
      await secureStore.set(secureStore.KEYS.INTEREST_PROFILE, JSON.stringify({ viewerId, ...profile }));
      if (__DEV__) console.info(profile.interestsOnboardingCompleted ? 'INTEREST_ONBOARDING_SKIPPED' : 'INTEREST_ONBOARDING_REQUIRED');
    } catch (error) {
      const cached = await secureStore.get(secureStore.KEYS.INTEREST_PROFILE);
      if (cached) {
        try {
          const profile = JSON.parse(cached) as { viewerId: string; interestCodes: string[]; interestsOnboardingCompleted: boolean };
          if (profile.viewerId === viewerId) {
            set({ selectedInterestIds: profile.interestCodes, hasCompletedInterestSelection: profile.interestsOnboardingCompleted, isServerResolved: true, resolutionFailed: false });
            if (__DEV__) console.info('OFFLINE_CACHE_USED');
            return;
          }
        } catch { /* Invalid optimization cache is ignored. */ }
      }
      throw error;
    }
  },
  toggleInterest: (interestId) => set((state) => ({ selectedInterestIds: state.selectedInterestIds.includes(interestId) ? state.selectedInterestIds.filter((id) => id !== interestId) : [...state.selectedInterestIds, interestId] })),
  setSelectedInterests: (interestIds) => set({ selectedInterestIds: [...new Set(interestIds)] }),
  saveInterests: async (completeOnboarding = true) => {
    const selectedInterestIds = get().selectedInterestIds;
    if (__DEV__) console.info('INTEREST_SELECTION_SAVE', selectedInterestIds);
    const auth = useAuthStore.getState();
    if (auth.sessionMode === 'demo-user' || auth.sessionMode === 'demo-partner') {
      set({ selectedInterestIds, hasCompletedInterestSelection: completeOnboarding, isServerResolved: true, resolutionFailed: false });
      await secureStore.set(secureStore.KEYS.INTEREST_PROFILE, JSON.stringify({
        viewerId: String(auth.user?.id ?? ''),
        interestCodes: selectedInterestIds,
        interestsOnboardingCompleted: completeOnboarding,
      }));
      if (__DEV__) console.info('INTEREST_ONBOARDING_COMPLETE');
      return;
    }
    const profile = await interestsApi.save(selectedInterestIds, completeOnboarding);
    set({ selectedInterestIds: profile.interestCodes ?? selectedInterestIds, hasCompletedInterestSelection: profile.interestsOnboardingCompleted, isServerResolved: true, resolutionFailed: false });
    const viewerId = String(useAuthStore.getState().user?.id ?? '');
    if (viewerId) await secureStore.set(secureStore.KEYS.INTEREST_PROFILE, JSON.stringify({ viewerId, ...profile }));
    if (__DEV__) console.info('INTEREST_ONBOARDING_COMPLETE');
  },
  /**
   * Trois essais, a 1 s, 2 s puis 4 s, avant de declarer l'echec.
   *
   * <p>`syncFromServer` sert deja le cache hors ligne : s'il reussit par ce chemin,
   * `isServerResolved` passe a vrai et on s'arrete la. Seul un echec complet -- pas de
   * reponse et pas de cache pour ce `viewerId` -- pose `resolutionFailed`.</p>
   *
   * <p>Ce qui n'est PAS fait ici, et c'est le coeur de la correction : aucune
   * conclusion sur `hasCompletedInterestSelection`. Tant qu'on ne sait pas, on ne
   * decide pas -- l'appelant affiche un ecran d'attente puis d'erreur.</p>
   */
  resolveFromServer: async (viewerId) => {
    // Un nouvel essai demande par l'utilisateur doit ramener l'ecran d'attente, pas
    // laisser l'ecran d'erreur affiche pendant les trois tentatives.
    if (get().resolutionFailed) set({ resolutionFailed: false });
    for (let attempt = 0; attempt < RETRY_DELAYS_MS.length; attempt += 1) {
      try {
        await get().syncFromServer(viewerId);
        if (get().isServerResolved) return;
      } catch {
        // L'erreur exacte est deja tracee par la couche HTTP ; ici seul le nombre
        // d'essais compte.
      }
      if (attempt < RETRY_DELAYS_MS.length - 1) await wait(RETRY_DELAYS_MS[attempt]);
    }
    if (!get().isServerResolved) {
      if (__DEV__) console.info('INTEREST_RESOLUTION_FAILED', { attempts: RETRY_DELAYS_MS.length });
      set({ resolutionFailed: true });
    }
  },
  markLocalSessionResolved: () => set({ isServerResolved: true, hasCompletedInterestSelection: true, resolutionFailed: false }),
  reset: () => { void secureStore.remove(secureStore.KEYS.INTEREST_PROFILE); set({ selectedInterestIds: [], hasCompletedInterestSelection: false, isHydrated: true, isServerResolved: false, resolutionFailed: false }); },
}));
