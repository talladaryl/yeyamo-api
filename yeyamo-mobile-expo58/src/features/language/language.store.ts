import * as SecureStore from 'expo-secure-store';
import { create } from 'zustand';
import {
  DEFAULT_LANGUAGE,
  fromDeviceLocale,
  fromServerLanguage,
  isAppLanguage,
  isServerLanguage,
  type AppLanguage,
} from './language.mapping';

/**
 * La langue de l'application : une seule source de verite (T1).
 *
 * <p><strong>Ce qui existait.</strong> `i18n.config.ts:9` gardait la langue dans
 * une variable de module, et `saveLanguage` se reduisait a l'affecter. Rien
 * n'etait persiste malgre le nom de la fonction, rien ne se re-rendait, et
 * `useLanguage` fabriquait une copie locale par composant : deux ecrans montes
 * avaient deux langues independantes.</p>
 *
 * <p><strong>Le stockage.</strong> `expo-secure-store`, et non AsyncStorage :
 * cette derniere n'est pas installee, et la consigne interdit toute nouvelle
 * dependance. C'est aussi ce qu'emploie `theme.store.ts:44` pour la meme sorte
 * de preference -- une seule facon de persister dans l'application.</p>
 */

const STORAGE_KEY = 'yeyamo-app-language-v1';
const ORIGIN_KEY = 'yeyamo-app-language-origin-v1';
/** Une synchronisation de profil restee en attente, a rejouer au demarrage. */
const PENDING_SYNC_KEY = 'yeyamo-app-language-pending-sync-v1';

export type LanguageOrigin =
  /** Premiere ouverture : deduite de la langue du telephone. */
  | 'device'
  /** Choisie sur un ecran d'avant connexion. */
  | 'auth-screen'
  /** Choisie dans Profil > Parametres > Langue. */
  | 'settings'
  /** Recue du profil serveur a la connexion. */
  | 'profile';

/** Les deux origines qu'un choix d'utilisateur peut porter. */
export type ChosenOrigin = Extract<LanguageOrigin, 'auth-screen' | 'settings'>;

type LanguageStore = {
  language: AppLanguage;
  origin: LanguageOrigin;
  isHydrated: boolean;
  /** Vrai quand une ecriture vers le profil a echoue et reste a rejouer. */
  pendingProfileSync: boolean;
  hydrateLanguage: () => Promise<void>;
  setLanguage: (next: AppLanguage, origin: ChosenOrigin) => Promise<void>;
  /** Applique la langue du profil serveur, sauf si l'utilisateur vient de choisir. */
  applyProfileLanguage: (serverValue: unknown) => Promise<void>;
  /** Oublie le choix d'avant connexion, une fois qu'il a ete pousse au profil. */
  clearAuthScreenChoice: () => void;
};

/**
 * La langue du telephone, sans dependance et sans module natif.
 *
 * <p>`expo-localization` n'est pas installe, et la consigne interdit toute
 * nouvelle dependance. `NativeModules` a ete ECARTE : avec la nouvelle
 * architecture de React Native 0.88, un module peut etre absent, et le repli
 * silencieux masquerait alors la panne au lieu de la montrer.</p>
 *
 * <p>`Intl.DateTimeFormat().resolvedOptions().locale` est rendu par le moteur
 * lui-meme, sans pont natif. Il suffit ici : on ne lui demande ni format ni
 * calendrier, seulement le nom de la locale.</p>
 */
export function deviceLocale(): string | null {
  try {
    const resolved = Intl.DateTimeFormat().resolvedOptions().locale;
    return typeof resolved === 'string' && resolved.trim() !== '' ? resolved : null;
  } catch {
    // Un moteur sans Intl rend null, et l'appelant retombe sur le francais.
    return null;
  }
}

async function readStoredLanguage(): Promise<AppLanguage | null> {
  try {
    const stored = await SecureStore.getItemAsync(STORAGE_KEY);
    return isAppLanguage(stored) ? stored : null;
  } catch {
    return null;
  }
}

async function readStoredOrigin(): Promise<LanguageOrigin | null> {
  try {
    const stored = await SecureStore.getItemAsync(ORIGIN_KEY);
    return stored === 'device' || stored === 'auth-screen' || stored === 'settings' || stored === 'profile'
      ? stored
      : null;
  } catch {
    return null;
  }
}

async function persist(language: AppLanguage, origin: LanguageOrigin): Promise<void> {
  try {
    await SecureStore.setItemAsync(STORAGE_KEY, language);
    await SecureStore.setItemAsync(ORIGIN_KEY, origin);
  } catch {
    /*
     * Un stockage indisponible ne doit pas empecher la langue de s'appliquer a
     * l'ecran : l'application reste utilisable, elle oubliera simplement le
     * choix a la prochaine ouverture.
     */
  }
}

async function markPendingSync(pending: boolean): Promise<void> {
  try {
    if (pending) await SecureStore.setItemAsync(PENDING_SYNC_KEY, '1');
    else await SecureStore.deleteItemAsync(PENDING_SYNC_KEY);
  } catch {
    /* sans effet sur l'affichage */
  }
}

/**
 * L'ecriture de la langue vers le profil serveur.
 *
 * <p>Injectee pour que le store reste testable sous Node, sans transport. Le
 * branchement reel est pose par `language.sync.ts`, qui connait la route du
 * profil ; le store, lui, ne connait que « ecrire, ou echouer ».</p>
 */
let pushToProfile: ((language: AppLanguage) => Promise<void>) | null = null;

export function setProfileLanguageWriter(writer: ((language: AppLanguage) => Promise<void>) | null): void {
  pushToProfile = writer;
}

/**
 * Pousse la langue vers le profil SANS jamais rejeter.
 *
 * <p>Regle 5 de la consigne : si l'appel serveur echoue, la langue locale est
 * quand meme appliquee. Un changement de langue ne doit jamais faire echouer un
 * ecran, ni bloquer une connexion.</p>
 */
async function pushQuietly(language: AppLanguage): Promise<boolean> {
  if (!pushToProfile) return false;
  try {
    await pushToProfile(language);
    return true;
  } catch {
    // Jamais l'erreur en clair : elle peut porter un corps de reponse.
    console.info('LANGUAGE_PROFILE_SYNC_DEFERRED');
    return false;
  }
}

export const useLanguageStore = create<LanguageStore>((set, get) => ({
  language: DEFAULT_LANGUAGE,
  origin: 'device',
  isHydrated: false,
  pendingProfileSync: false,

  hydrateLanguage: async () => {
    const stored = await readStoredLanguage();
    const storedOrigin = await readStoredOrigin();
    /*
     * Regle 1 : a la PREMIERE ouverture seulement, la langue du telephone
     * decide. Des qu'un choix est stocke, il l'emporte -- y compris apres une
     * deconnexion, ce que verifie `_test_language_persists_across_logout.js`.
     */
    const language = stored ?? fromDeviceLocale(deviceLocale());
    const origin: LanguageOrigin = stored ? storedOrigin ?? 'settings' : 'device';
    if (!stored) {
      await persist(language, origin);
      // L'origine seulement, et la langue retenue : aucune donnee personnelle.
      console.info('LANGUAGE_RESOLVED_FROM_DEVICE', JSON.stringify({ language }));
    }

    let pending = false;
    try {
      pending = (await SecureStore.getItemAsync(PENDING_SYNC_KEY)) === '1';
    } catch {
      pending = false;
    }
    set({ language, origin, isHydrated: true, pendingProfileSync: pending });

    // Regle 5, seconde moitie : la synchronisation est retentee a l'ouverture.
    if (pending) {
      const done = await pushQuietly(language);
      if (done) {
        await markPendingSync(false);
        set({ pendingProfileSync: false });
      }
    }
  },

  setLanguage: async (next, origin) => {
    if (!isAppLanguage(next)) return;
    await persist(next, origin);
    // L'ecran change AVANT l'aller-retour reseau : le basculement est immediat.
    set({ language: next, origin });

    if (origin === 'settings') {
      const done = await pushQuietly(next);
      await markPendingSync(!done);
      set({ pendingProfileSync: !done });
    }
    /*
     * Pour `auth-screen`, il n'y a pas encore de session : rien n'est pousse
     * maintenant. `applyProfileLanguage` verra l'origine a la connexion et
     * enverra ce choix au profil -- c'est la regle 3.
     */
  },

  applyProfileLanguage: async (serverValue) => {
    const current = get();
    if (current.origin === 'auth-screen') {
      /*
       * Regle 3 : un choix fait sur l'ecran de connexion PENDANT cette visite
       * gagne, et part au profil. On n'ecrase donc pas, on pousse.
       */
      const done = await pushQuietly(current.language);
      await markPendingSync(!done);
      set({ pendingProfileSync: !done });
      return;
    }
    /*
     * Une valeur ABSENTE n'est pas une valeur francaise.
     *
     * <p>`fromServerLanguage(undefined)` rend `'fr'` par securite, ce qui est
     * juste pour un affichage mais faux ici : si le profil ne dit rien, ecraser
     * un `'en'` deja stocke par `'fr'` ferait perdre le choix de
     * l'utilisateur. On ne touche donc a rien, et on le trace.</p>
     */
    if (!isServerLanguage(serverValue)) {
      console.info('LANGUAGE_PROFILE_ABSENT_KEEPING_LOCAL');
      return;
    }
    const fromProfile = fromServerLanguage(serverValue);
    await persist(fromProfile, 'profile');
    set({ language: fromProfile, origin: 'profile' });
  },

  clearAuthScreenChoice: () => {
    if (get().origin === 'auth-screen') set({ origin: 'profile' });
  },
}));

/**
 * La langue courante, hors composant.
 *
 * <p>Pour `errors.ts` et les formateurs, qui ne sont pas des composants et
 * lisent l'etat au moment de l'appel.</p>
 */
export function currentLanguage(): AppLanguage {
  return useLanguageStore.getState().language;
}
