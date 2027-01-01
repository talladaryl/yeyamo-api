import '../../global.css';
import { useTypedT, useT } from '@/features/language/useT';
import { useLanguageStore } from '@/features/language/language.store';
import { installLanguageProfileSync } from '@/features/language/language.sync';
import { useEffect, useRef, useState } from 'react';
import { Alert, AppState, Appearance, Platform, TouchableOpacity, View } from 'react-native';
import { DarkTheme, DefaultTheme, Stack, ThemeProvider, useGlobalSearchParams, useRouter, useSegments } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import { QueryClientProvider, onlineManager } from '@tanstack/react-query';
import { queryClient } from '@/services/query/query-client';
import NetInfo from '@react-native-community/netinfo';
import { StatusBar } from 'expo-status-bar';
import { NavigationBar } from 'expo-navigation-bar';
import * as SystemUI from 'expo-system-ui';
import { GestureHandlerRootView } from 'react-native-gesture-handler';
import { BottomSheetModalProvider } from '@gorhom/bottom-sheet';
import { registerUnauthenticatedHandler } from '@/services/api/client';
import { authService } from '@/features/auth/auth.service';
import { useAuthStore } from '@/features/auth/auth.store';
import { useOnboardingStore } from '@/features/onboarding/onboarding.store';
import { useThemeStore } from '@/features/theme/theme.store';
import { themeColors, type ResolvedTheme } from '@/constants/theme';
import { useInterestsStore } from '@/features/interests/interests.store';
import { useCountryStore } from '@/features/country/country.store';
import { countryApi } from '@/features/country/country.api';
import { mapCountryConfiguration } from '@/features/country/country.mappers';
import { traceCountryRuntime } from '@/features/country/country.runtime-trace';
import {
  subscribeToNotificationEvents,
  subscribeToPushTokenChanges,
  synchronizePushToken,
  flushPendingNotificationNavigation,
} from '@/features/notifications/push.service';
import { rememberCurrentSegments } from '@/features/navigation/modal-stack';
import { AppErrorScreen } from '@/components/ui/AppErrorScreen';
import { FEED_QUERY_KEY } from '@/features/feed/useFeed';
import { STORIES_QUERY_KEY } from '@/features/story/useStory';
import { traceMessageRuntime, traceSocialRuntime } from '@/features/social/social.runtime-trace';
import { useChatStore } from '@/features/chat/chat.store';
import type { ErrorBoundaryProps } from 'expo-router';
import { useNetworkStore } from '@/features/network/network.store';
import { useAppIsActive } from '@/hooks/useAppIsActive';
import { videoPlayback } from '@/features/media/playback';
import { OfflineBanner } from '@/components/network/OfflineBanner';
import { StartupSplash } from '@/components/onboarding/StartupSplash';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { ErrorState } from '@/components/ui/ViewStates';
import { interestsApi } from '@/features/interests/interests.api';
import type { AppApiError } from '@/types/api.types';
import ENV from '@/config/env';
import { clearLocalDevelopmentSession } from '@/features/auth/dev-session';



/*
 * F6.4. `initialRouteName` est DEPRECIE par expo-router 58, qui avertit
 * « `unstable_settings.initialRouteName` is deprecated. Use
 * `unstable_settings.anchor` instead. » a chaque demarrage. Les deux autres
 * layouts du projet -- `(create)` et `(partner)` -- emploient deja `anchor` ;
 * celui-ci etait le dernier a ne pas suivre.
 */
export const unstable_settings = {
  anchor: 'index',
};

/**
 * Plafond des reprises automatiques de l'amorcage pays par session. Au-dela,
 * seule la reprise manuelle de l'ecran « Creer » reste possible : c'est ce qui
 * garantit qu'un serveur durablement en panne ne declenche pas une boucle de
 * requetes, meme si le reseau ou le premier plan oscillent.
 */
const MAXIMUM_AUTOMATIC_COUNTRY_RETRIES = 3;

function androidNavigationTheme(resolvedTheme: ResolvedTheme) {
  const base = resolvedTheme === 'dark' ? DarkTheme : DefaultTheme;
  const { primary, background, card, text, border } = themeColors[resolvedTheme];
  return { ...base, colors: { ...base.colors, primary, background, card, text, border } };
}

/** iOS garde le theme par defaut d'Expo Router : son rendu ne doit pas changer. */
const NAVIGATION_THEMES = Platform.OS === 'android'
  ? { light: androidNavigationTheme('light'), dark: androidNavigationTheme('dark') }
  : { light: DefaultTheme, dark: DefaultTheme };

export function ErrorBoundary({ error, retry }: ErrorBoundaryProps) {
  return <AppErrorScreen error={error} onRetry={retry} />;
}

export default function RootLayout() {
  return (
    <GestureHandlerRootView style={{ flex: 1 }}>
      <QueryClientProvider client={queryClient}>
        {/* Required by every BottomSheetModal of the Feed (comments, actions).
            It must sit inside GestureHandlerRootView and wrap the navigation. */}
        <BottomSheetModalProvider>
          <RootNavigator />
        </BottomSheetModalProvider>
      </QueryClientProvider>
    </GestureHandlerRootView>
  );
}

function RootNavigator() {
  const translate = useTypedT();
  const router = useRouter();
  const segments = useSegments();
  /** H2 3.3 : `mode=edit` distingue une visite deliberee d'un atterrissage. */
  const searchParams = useGlobalSearchParams<{ mode?: string }>();
  const [minimumSplashElapsed, setMinimumSplashElapsed] = useState(false);
  const [maximumSplashElapsed, setMaximumSplashElapsed] = useState(false);
  const setConnected = useNetworkStore((state) => state.setConnected);
  const {
    colors,
    resolvedTheme,
    hydrateTheme,
    syncSystemTheme,
  } = useThemeStore();
  // T1 : la langue est hydratee au demarrage, comme le theme.
  const t = useT();
  const hydrateLanguage = useLanguageStore((state) => state.hydrateLanguage);
  const { user, isAuthenticated, isHydrated, sessionMode } = useAuthStore();
  const {
    hasCompletedInterestSelection,
    isHydrated: areInterestsHydrated,
    isServerResolved: areInterestsServerResolved,
    resolutionFailed: interestsResolutionFailed,
    hydrate: hydrateInterests,
    resolveFromServer: resolveInterestsFromServer,
    markLocalSessionResolved,
  } = useInterestsStore();
  const {
    hasCompletedLaunchFlow,
    isHydrated: isOnboardingHydrated,
    checkOnboardingStatus,
  } = useOnboardingStore();
  const hydrateCountry = useCountryStore((state) => state.hydrate);

  // H1.4. La route affichee est publiee pour `openDetail`, qui doit savoir si
  // l'on se trouve dans une modale avant d'empiler une fiche. La navigation
  // declenchee par une notification se fait hors de React : elle n'a aucun
  // crochet a sa disposition.
  useEffect(() => {
    rememberCurrentSegments(segments as readonly string[]);
  }, [segments]);
  const isCountryHydrated = useCountryStore((state) => state.isHydrated);
  const countryResolutionStatus = useCountryStore((state) => state.resolutionStatus);
  const selectedCountryCode = useCountryStore((state) => state.selectedCountryCode);
  const selectCountry = useCountryStore((state) => state.selectCountry);
  const applyCountryProfile = useCountryStore((state) => state.applyProfilePreferences);
  const setCountryProfileLoading = useCountryStore((state) => state.setProfileLoading);
  const markCountryConfigurationUnavailable = useCountryStore((state) => state.markConfigurationUnavailable);
  const countryBootstrapAttempt = useCountryStore((state) => state.bootstrapAttempt);
  const retryCountryBootstrap = useCountryStore((state) => state.retryCountryBootstrap);
  const isNetworkConnected = useNetworkStore((state) => state.isConnected);
  const appIsActive = useAppIsActive();
  const previousAuthUserId = useRef<string | null>(null);
  // Verrou de l'amorcage profil : la cle porte la paire
  // (identifiant authentifie, bootstrapAttempt). Une meme tentative ne relance
  // donc jamais /users/me, mais une reprise volontaire le peut.
  const countryProfileBootstrapKey = useRef<string | null>(null);
  // Reprises automatiques apres COUNTRY_ERROR, bornees par session.
  const countryAutoRetries = useRef(0);
  const previousNetworkConnected = useRef<boolean | null>(null);
  const previousAppIsActive = useRef(true);
  const backendSessionEligible = sessionMode !== 'backend'
    || Boolean(user && (!user.email || user.email_verified));

  /**
   * Une adresse e-mail non verifiee ne detruit plus la session (C2 F2).
   *
   * <p>Avant : `clearLocalSession('SESSION_INELIGIBLE')`, c'est-a-dire une
   * deconnexion forcee, sans aucun rafraichissement tente, decidee par le mobile
   * a partir d'un seul champ -- `email_verified`. Or `toAuthUser` le derive de
   * `emailVerifiedAt` : une reponse de profil qui omet ce champ le rend faux, et
   * la session de quelqu'un de parfaitement verifie partait a la poubelle. C'est
   * la meme faute qu'en C1 S2 : conclure a la place du serveur.</p>
   *
   * <p>Maintenant : la session reste en place, et seule la navigation change --
   * vers l'ecran de code si on connait l'adresse, vers la connexion sinon. Si le
   * serveur refuse vraiment cette session, il repondra 401 et le chemin de
   * rafraichissement tranchera, lui seul.</p>
   */
  useEffect(() => {
    if (!isHydrated || !isAuthenticated || backendSessionEligible) return;
    // Aucune adresse e-mail dans la trace.
    if (__DEV__) console.info('SESSION_EMAIL_UNVERIFIED');
    const email = useAuthStore.getState().user?.email;
    router.replace(email
      ? { pathname: '/(auth)/verify-code', params: { email } }
      : '/(auth)/login');
  }, [backendSessionEligible, isAuthenticated, isHydrated, router]);

  useEffect(() => {
    const minimum = setTimeout(() => setMinimumSplashElapsed(true), 2600);
    const maximum = setTimeout(() => setMaximumSplashElapsed(true), 6000);
    const unsubscribe = NetInfo.addEventListener((state) => {
      const connected = state.isConnected !== false && state.isInternetReachable !== false;
      setConnected(connected);
      onlineManager.setOnline(connected);
    });
    return () => { clearTimeout(minimum); clearTimeout(maximum); unsubscribe(); };
  }, [setConnected]);

  // Register 401 handler — clears store and redirects to login
  useEffect(() => {
    registerUnauthenticatedHandler(() => {
      // A terminal 401 must also tear down the persisted session and STOMP
      // connection so a subsequent account cannot inherit this identity.
      void authService.clearLocalSession('TERMINAL_401');
      Alert.alert(translate('ui.sessionExpired'), translate('ui.yourSessionHasExpiredSignInAgain'));
      router.replace('/(auth)/login');
    });
  }, [translate, router]);

  // Hydrate session from SecureStore on boot
  useEffect(() => {
    void (async () => {
      if (__DEV__ && ENV.DEV_FORCE_CLEAN_SESSION) {
        await clearLocalDevelopmentSession(queryClient);
      }
      /*
       * T1. `installLanguageProfileSync` AVANT `hydrateLanguage` : l'hydratation
       * rejoue une synchronisation restee en attente, et elle a besoin que
       * l'ecrivain soit deja pose pour la reussir.
       */
      installLanguageProfileSync();
      await Promise.all([
        checkOnboardingStatus(),
        hydrateTheme(),
        hydrateLanguage(),
        hydrateInterests(),
        hydrateCountry(),
      ]);
      await authService.hydrate();
    })();
  }, [hydrateCountry, hydrateInterests, hydrateTheme, hydrateLanguage, checkOnboardingStatus]);

  // C1, defauts n.2 et n.3. Ces deux effets concluaient a la place du serveur.
  //
  // Avant : en cas d'echec de `/users/me/interests`, ou simplement au bout du
  // minuteur du logo, `markResolutionUnavailable()` posait
  // `hasCompletedInterestSelection: true`. Le garde de navigation envoyait alors
  // l'utilisateur AU FIL -- il n'a jamais vu l'ecran des centres d'interet (n.3).
  // Et entre l'echec et le minuteur, le garde sortait sans naviguer : ecran blanc
  // apres l'animation du logo (n.2). Les deux symptomes, un seul mecanisme.
  //
  // Maintenant : trois essais a 1 s, 2 s et 4 s, puis `resolutionFailed`. Aucune
  // conclusion sur les donnees ; l'ecran d'attente puis d'erreur est rendu plus bas.
  useEffect(() => {
    if (!isHydrated || !isAuthenticated || !user || areInterestsServerResolved) return;
    if (useAuthStore.getState().sessionMode !== 'backend') {
      markLocalSessionResolved();
      return;
    }
    void resolveInterestsFromServer(String(user.id));
  }, [areInterestsServerResolved, isAuthenticated, isHydrated, markLocalSessionResolved, resolveInterestsFromServer, user]);

  useEffect(() => {
    if (!isHydrated || !isAuthenticated || useAuthStore.getState().sessionMode !== 'backend') return;
    void interestsApi.activity(false).catch(() => undefined);
    const subscription = AppState.addEventListener('change', (state) => {
      if (state === 'active') void interestsApi.activity(false).catch(() => undefined);
    });
    return () => subscription.remove();
  }, [isAuthenticated, isHydrated, user?.id]);

  useEffect(() => {
    const subscription = Appearance.addChangeListener(() => {
      syncSystemTheme();
    });

    return () => subscription.remove();
  }, [syncSystemTheme]);

  useEffect(() => {
    if (Platform.OS !== 'android') return;
    // Fond de la fenetre native, visible derriere les barres systeme.
    void SystemUI.setBackgroundColorAsync(colors.background).catch(() => undefined);
  }, [colors.background]);

  useEffect(() => {
    let unsubscribe: () => void = () => undefined;
    void subscribeToNotificationEvents(() => {
      queryClient.invalidateQueries({ queryKey: ['notifications'] });
      // R2-022, troisieme declencheur. Le profil partenaire est marque perime a
      // la reception d'une notification : si la decision vient d'etre prise, son
      // statut change, et `usePartnerRoleSync` -- monte par l'espace partenaire --
      // rafraichit alors le jeton pour y faire entrer le role PARTNER.
      //
      // Invalide a chaque notification et non sur le seul type « decision
      // partenaire » : le type exact de la charge poussee n'est pas garanti par un
      // contrat, et se tromper de chaine signifierait ne jamais declencher. Le
      // cout est nul quand la requete n'est pas montee -- `invalidateQueries` la
      // marque perimee sans rien appeler.
      queryClient.invalidateQueries({ queryKey: ['partner', 'backend', 'profile'] });
    }).then((cleanup) => {
      unsubscribe = cleanup;
    });
    return () => unsubscribe();
  }, []);

  useEffect(() => {
    if (!isAuthenticated || !isHydrated || useAuthStore.getState().sessionMode !== 'backend') return;
    flushPendingNotificationNavigation();
    void synchronizePushToken();
    let unsubscribe: () => void = () => undefined;
    void subscribeToPushTokenChanges().then((cleanup) => {
      unsubscribe = cleanup;
    });
    return () => unsubscribe();
  }, [isAuthenticated, isHydrated, user?.id]);

  // A cache must be scoped to its viewer even when a host replaces session A
  // by session B without unmounting the React Query provider.
  useEffect(() => {
    if (!isHydrated) return;
    const currentUserId = isAuthenticated && user ? String(user.id) : null;
    const previousUserId = previousAuthUserId.current;
    if (previousUserId !== currentUserId) {
      traceSocialRuntime('AUTH_SESSION_CHANGED', { previousUserId, currentUserId });
      if (previousUserId) {
        [FEED_QUERY_KEY, STORIES_QUERY_KEY, ['profile'], ['social'], ['post'], ['interactions'], ['place-suggestions']]
          .forEach((queryKey) => queryClient.removeQueries({ queryKey }));
        [['messaging'], ['conversations'], ['messages'], ['notifications']]
          .forEach((queryKey) => queryClient.removeQueries({ queryKey }));
        useChatStore.getState().reset();
        traceSocialRuntime('SOCIAL_CACHE_RESET', { previousUserId, currentUserId });
        traceSocialRuntime('PROFILE_CACHE_RESET', { previousUserId, currentUserId });
        traceSocialRuntime('FEED_VIEWER_RESET', { previousUserId, currentUserId });
        traceSocialRuntime('INTERACTION_VIEWER_RESET', { previousUserId, currentUserId });
        traceSocialRuntime('STORY_VIEWER_RESET', { previousUserId, currentUserId });
        traceMessageRuntime('MESSAGE_ACCOUNT_RESET', { previousUserId, currentUserId });
      }
      previousAuthUserId.current = currentUserId;
    }
  }, [isAuthenticated, isHydrated, user]);

  // Protected feed and story queries must never leak a previous session or
  // remain failed after a newly restored/authenticated session becomes ready.
  useEffect(() => {
    if (!isHydrated) return;
    // Cache removal belongs exclusively to the identity-change effect above.
    // Keeping a second logout cleanup here caused the same query families to
    // be reset twice when an account signed out. A cold unauthenticated boot
    // has no authenticated cache to clear.
    if (!isAuthenticated) return;
    void queryClient.invalidateQueries({ queryKey: FEED_QUERY_KEY });
    void queryClient.invalidateQueries({ queryKey: STORIES_QUERY_KEY });
  }, [isAuthenticated, isHydrated, user?.id]);

  // Profile remains the source of truth once authenticated. The persisted
  // selection only avoids a blank UI while the profile request is in flight.
  useEffect(() => {
    if (!isAuthenticated) {
      countryProfileBootstrapKey.current = null;
      countryAutoRetries.current = 0;
      return;
    }
    if (!isHydrated || !isCountryHydrated || useAuthStore.getState().sessionMode !== 'backend') return;
    const authenticatedUserId = user?.id ? String(user.id) : null;
    const bootstrapKey = `${authenticatedUserId}#${countryBootstrapAttempt}`;
    if (!authenticatedUserId || countryProfileBootstrapKey.current === bootstrapKey) return;
    // Resolve the profile country once per (authenticated identity, attempt).
    // Country configuration state changes must never restart /users/me
    // indefinitely; only an explicit retryCountryBootstrap() can, by moving
    // bootstrapAttempt forward.
    countryProfileBootstrapKey.current = bootstrapKey;
    let active = true;
    setCountryProfileLoading();
    traceCountryRuntime('PROFILE_COUNTRY_REQUEST', { queryKey: ['countries', 'profile', 'backend'], url: '/users/me' });
    void countryApi.myPreferences()
      .then(async (preferences) => {
        traceCountryRuntime('PROFILE_COUNTRY_RESPONSE', {
          queryKey: ['countries', 'profile', 'backend'],
          url: '/users/me',
          rawCountryCode: preferences.countryCode ?? null,
          normalizedCountryCode: preferences.countryCode?.toUpperCase() ?? null,
        });
        if (active) await applyCountryProfile(preferences);
      })
      .catch(() => {
        traceCountryRuntime('PROFILE_COUNTRY_ERROR', { queryKey: ['countries', 'profile', 'backend'], url: '/users/me' });
        if (active) markCountryConfigurationUnavailable();
      });
    return () => { active = false; };
  }, [applyCountryProfile, countryBootstrapAttempt, isAuthenticated, isCountryHydrated, isHydrated, markCountryConfigurationUnavailable, setCountryProfileLoading, user?.id]);

  useEffect(() => {
    if (!selectedCountryCode) return;
    // Do not issue Create reference/configuration requests from a stale
    // SecureStore country while the authoritative backend profile is loading.
    if (useAuthStore.getState().sessionMode === 'backend' && countryResolutionStatus === 'PROFILE_LOADING') return;
    // COUNTRY_ERROR is terminal for this bootstrap attempt. Without this guard,
    // marking the request unavailable retriggers this effect indefinitely.
    if (countryResolutionStatus !== 'COUNTRY_LOADING') return;
    let active = true;
    traceCountryRuntime('COUNTRY_CONFIGURATION_REQUEST', { queryKey: ['countries', 'configuration', selectedCountryCode], countryCode: selectedCountryCode });
    const loadConfiguration = () => Promise.all([
      countryApi.configuration(selectedCountryCode),
      countryApi.features(selectedCountryCode),
    ]);
    // Le disjoncteur de la Gateway reste ouvert 15 s
    // (resilience4j.circuitbreaker...wait-duration-in-open-state). Une seule
    // reprise a 750 ms ne le franchissait jamais : 4 tentatives reparties sur
    // 17 s le franchissent (cf. RAPPORT_15 D2).
    const retryDelaysMs = [2_000, 5_000, 10_000];
    const totalAttempts = retryDelaysMs.length + 1;
    void (async () => {
      let attempt = 0;
      let lastError: AppApiError | null = null;
      while (attempt < totalAttempts) {
        attempt += 1;
        try {
          const [configuration, features] = await loadConfiguration();
          if (!active) return;
          traceCountryRuntime('COUNTRY_CONFIGURATION_RESPONSE', {
            queryKey: ['countries', 'configuration', selectedCountryCode],
            countryCode: selectedCountryCode,
            attempt,
          });
          await selectCountry(mapCountryConfiguration(configuration, features));
          return;
        } catch (error) {
          lastError = error as AppApiError;
          // Reseau coupe : inutile d'attendre, la reprise au retour du reseau
          // prendra le relais.
          if (!active || useNetworkStore.getState().isConnected === false) break;
          if (attempt >= totalAttempts) break;
          traceCountryRuntime('COUNTRY_CONFIGURATION_RETRY', {
            queryKey: ['countries', 'configuration', selectedCountryCode],
            countryCode: selectedCountryCode,
            attempt: attempt + 1,
            delayMs: retryDelaysMs[attempt - 1],
          });
          await new Promise((resolve) => setTimeout(resolve, retryDelaysMs[attempt - 1]));
          if (!active) return;
        }
      }
      if (!active) return;
      traceCountryRuntime('COUNTRY_CONFIGURATION_ERROR', {
        queryKey: ['countries', 'configuration', selectedCountryCode],
        countryCode: selectedCountryCode,
        url: lastError?.requestUrl,
        method: lastError?.method,
        httpStatus: lastError?.status,
        axiosCode: lastError?.axiosCode,
        backendErrorCode: lastError?.code,
        // Cause exacte du repli 503 de la Gateway
        // (en-tete X-Gateway-Fallback-Reason), sans laquelle un 503 reste opaque.
        fallbackReason: lastError?.fallbackReason ?? null,
        message: lastError?.message,
        isNetworkError: lastError?.isNetworkError,
        attempt,
      });
      markCountryConfigurationUnavailable();
    })();
    return () => { active = false; };
  }, [countryResolutionStatus, markCountryConfigurationUnavailable, selectCountry, selectedCountryCode]);

  // Un amorcage pays reussi remet le quota de reprises automatiques a zero :
  // une panne plus tard dans la session disposera de nouveau de ses 3 reprises.
  useEffect(() => {
    if (countryResolutionStatus === 'COUNTRY_READY') countryAutoRetries.current = 0;
  }, [countryResolutionStatus]);

  /**
   * CP 1.2. Le filet de securite de la lecture : l'arriere-plan arrete TOUT.
   *
   * <p>Chaque ecran porte deja sa garde de focus, mais ce filet ne depend
   * d'aucun ecran : un lecteur qu'on aurait oublie d'inscrire a une garde, ou
   * laisse par un ecran en cours de demontage, s'arrete quand meme ici.</p>
   */
  useEffect(() => {
    if (!appIsActive) videoPlayback.pauseAll();
  }, [appIsActive]);

  /**
   * Reprises automatiques de l'amorcage pays apres COUNTRY_ERROR.
   *
   * <p>Sans elles, un echec de `/users/me` ou de la configuration laissait le
   * menu « Creer » vide jusqu'au redemarrage complet de l'application
   * (cf. RAPPORT_15 D2). Deux declencheurs seulement, tous deux ponctuels :
   * le retour du reseau et le retour de l'application au premier plan. Le quota
   * de 3 reprises par session borne definitivement la boucle que les gardes
   * d'origine evitaient en rendant l'etat terminal.</p>
   */
  useEffect(() => {
    const networkRecovered = previousNetworkConnected.current === false && isNetworkConnected === true;
    const appResumed = !previousAppIsActive.current && appIsActive;
    previousNetworkConnected.current = isNetworkConnected;
    previousAppIsActive.current = appIsActive;
    if (!networkRecovered && !appResumed) return;
    if (countryResolutionStatus !== 'COUNTRY_ERROR') return;
    if (countryAutoRetries.current >= MAXIMUM_AUTOMATIC_COUNTRY_RETRIES) return;
    countryAutoRetries.current += 1;
    traceCountryRuntime('COUNTRY_BOOTSTRAP_RETRY', {
      trigger: networkRecovered ? 'network' : 'foreground',
      bootstrapAttempt: countryBootstrapAttempt + 1,
      automaticRetry: countryAutoRetries.current,
    });
    retryCountryBootstrap();
  }, [appIsActive, countryBootstrapAttempt, countryResolutionStatus, isNetworkConnected, retryCountryBootstrap]);

  // Route guard — runs after hydration
  useEffect(() => {
    if (!isHydrated || !isOnboardingHydrated || !areInterestsHydrated) return;
    // Tant que le serveur n'a pas repondu, on ne navigue pas : c'est le rendu qui
    // affiche l'attente puis l'erreur (voir plus bas). Ce `return` ne produit plus
    // d'ecran blanc, parce que `awaitingInterests` et `interestsUnavailable`
    // couvrent desormais les deux cas.
    if (isAuthenticated && backendSessionEligible && !areInterestsServerResolved) return;

    const inAuthGroup = segments[0] === '(auth)';
    const inOnboardingGroup = segments[0] === '(onboarding)';
    const inInterests = segments[0] === 'interests';
    /*
     * H2 3.3. Les centres d'interet OUVERTS DEPUIS LES PARAMETRES survivent au
     * garde.
     *
     * <p><strong>Le defaut.</strong> La derniere branche de ce garde renvoyait
     * vers le fil tout compte deja passe par la selection, `inInterests` compris.
     * Parametres > « Centres d'interet » poussait bien `/interests?mode=edit`,
     * l'ecran lisait bien ce mode -- mais le garde le remplacait aussitot par
     * `/(tabs)`. L'entree du menu ouvrait donc le FIL, et rien dans l'ecran ne
     * pouvait l'empecher : la decision est prise ici, au-dessus de lui.</p>
     *
     * <p>La raison d'etre du garde reste entiere : un compte qui n'a PAS encore
     * choisi ses centres d'interet y est toujours ramene, et le fil reste
     * inaccessible tant que ce n'est pas fait. Seule la visite deliberee, par le
     * menu, est desormais distinguee d'un atterrissage accidentel.</p>
     */
    const inInterestsEditing = inInterests && searchParams.mode === 'edit';
    // C2 F1. L'etape 5 de l'inscription partenaire doit survivre au garde : c'est
    // lui qui, avant cette correction, ecrasait la redirection posee par
    // `verify-code.tsx` et laissait le partenaire arriver au fil sans piece.
    // `segments` est type sur les routes deja generees dans `.expo/types` ; la
    // comparaison passe par la vue chaine, comme `routeSegments` plus bas.
    const inPartnerIdentity = (segments as readonly string[])[0] === 'partner-identity';
    // Route groups are omitted from usePathname(): both `index` and
    // `(tabs)/index` have pathname `/`. Segments are required to distinguish
    // them and avoid redirecting the Feed to itself forever.
    const routeSegments = segments as readonly string[];
    const inRootIndex = routeSegments.length === 0 || routeSegments[0] === 'index';

    // Every cold launch starts with the animated logo and keeps the full
    // onboarding group accessible until the user finishes or skips it.
    if (!hasCompletedLaunchFlow) {
      if (!inOnboardingGroup) {
        router.replace('/(onboarding)/step1');
      }
      return;
    }

    if ((!isAuthenticated || !backendSessionEligible) && !inAuthGroup && !inOnboardingGroup) {
      router.replace('/(auth)/login');
    } else if (
      isAuthenticated && backendSessionEligible
      && !hasCompletedInterestSelection
      && !inInterests
      && !inPartnerIdentity
      && !inAuthGroup
    ) {
      router.replace('/interests');
    } else if (
      isAuthenticated && backendSessionEligible
      && hasCompletedInterestSelection
      && (inRootIndex || inAuthGroup || inOnboardingGroup || (inInterests && !inInterestsEditing))
    ) {
      // A partner keeps the complete consumer experience. Professional tools are
      // exposed from the Profile tab instead of replacing the main navigation.
      router.replace('/(tabs)');
    }
  }, [
    isAuthenticated,
    backendSessionEligible,
    isHydrated,
    isOnboardingHydrated,
    areInterestsHydrated,
    areInterestsServerResolved,
    hasCompletedLaunchFlow,
    hasCompletedInterestSelection,
    user?.user_type,
    segments,
    // H2 3.3 : le garde doit se rejouer quand `mode` change, sans quoi revenir
    // des parametres sur l'ecran des centres d'interet garderait la decision
    // prise pour la visite precedente.
    searchParams.mode,
    router,
  ]);

  // C1, defaut n.3. Tant que le serveur n'a pas dit si l'utilisateur a choisi ses
  // centres d'interet, on attend -- on ne va NI au fil NI a l'ecran de choix. Au bout
  // des trois essais, `resolutionFailed` ouvre un ecran d'erreur avec « Reessayer »,
  // jamais le fil.
  const awaitingInterests = isAuthenticated && backendSessionEligible
    && !areInterestsServerResolved && !interestsResolutionFailed;
  const interestsUnavailable = isAuthenticated && backendSessionEligible
    && !areInterestsServerResolved && interestsResolutionFailed;

  const bootstrapReady = isHydrated && isOnboardingHydrated && areInterestsHydrated
    && (!isAuthenticated || !backendSessionEligible || areInterestsServerResolved);
  // `maximumSplashElapsed` ne doit plus court-circuiter l'attente des centres
  // d'interet : c'est ce raccourci qui produisait l'ecran blanc du defaut n.2.
  if (!minimumSplashElapsed || (!bootstrapReady && !maximumSplashElapsed) || awaitingInterests) {
    return <StartupSplash />;
  }

  if (interestsUnavailable) {
    // Composants existants, pas de nouvel ecran : `ErrorState` porte deja le bouton
    // « Reessayer », et `SafeScreen` les marges de l'appareil.
    return (
      <>
        <StatusBar style={resolvedTheme === 'dark' ? 'light' : 'dark'} />
        <NavigationBar style={resolvedTheme === 'dark' ? 'light' : 'dark'} />
        <SafeScreen>
          <ErrorState
            title={t('profile.unavailableTitle')}
            message={t('profile.unavailableMessage')}
            retry={() => { if (user) void resolveInterestsFromServer(String(user.id)); }}
          />
        </SafeScreen>
      </>
    );
  }

  return (
    <ThemeProvider value={NAVIGATION_THEMES[resolvedTheme]}>
      <StatusBar style={resolvedTheme === 'dark' ? 'light' : 'dark'} />
      {/* Sans effet hors Android. Le style designe la couleur des boutons. */}
      <NavigationBar style={resolvedTheme === 'dark' ? 'light' : 'dark'} />
      <View className="flex-1" style={{ backgroundColor: colors.background }}>
      <Stack initialRouteName="index" screenOptions={{ headerShown: false, animation: 'fade', contentStyle: { backgroundColor: colors.background } }}>
        <Stack.Screen name="index" />
        <Stack.Screen name="(onboarding)" />
        <Stack.Screen name="(auth)" />
        <Stack.Screen name="(tabs)" />
        <Stack.Screen name="interests" options={{ presentation: 'card' }} />
        {/* C2 F1. Etape 5 de l'inscription partenaire. Route racine, comme
            `interests`, pour que le garde ci-dessus la connaisse et ne la renvoie
            pas au fil. */}
        <Stack.Screen name="partner-identity" options={{ presentation: 'card' }} />
        <Stack.Screen
          name="(post)/[id]"
          options={{
            presentation: 'modal',
            animation: 'slide_from_bottom',
            headerShown: true,
            headerStyle: { backgroundColor: colors.background },
            headerTintColor: colors.text,
            headerTitle: translate('create.publication'),
            headerTitleStyle: { fontWeight: '600' },
            headerLeft: () => (
              <TouchableOpacity onPress={() => router.back()} className="ml-2">
                <Ionicons name="close" size={28} color={colors.text} />
              </TouchableOpacity>
            ),
          }}
        />
        <Stack.Screen
          name="(post)/[id]/comments"
          options={{
            presentation: 'transparentModal',
            animation: 'slide_from_bottom',
            contentStyle: { backgroundColor: 'transparent' },
          }}
        />
        <Stack.Screen
          name="(chat)/[id]"
          options={{ headerShown: false, animation: 'slide_from_right', presentation: 'card' }}
        />
        <Stack.Screen
          name="(chat)/new"
          options={{ headerShown: false, animation: 'slide_from_right', presentation: 'card' }}
        />
        <Stack.Screen
          name="(chat)/info/[id]"
          options={{ headerShown: false, animation: 'slide_from_right', presentation: 'card' }}
        />
        <Stack.Screen
          name="(chat)/tools/[section]"
          options={{ headerShown: false, animation: 'slide_from_right', presentation: 'card' }}
        />
        <Stack.Screen
          name="(story)/[id]"
          options={{ presentation: 'fullScreenModal', animation: 'fade' }}
        />
        {/* T2-A 3.2 et 3.3. `presentation: 'card'` est DÉCLARÉ.
            Sans lui, une route poussée alors qu'une modale est en dessous dans
            la même pile — `(post)/[id]` et `(story)/[id]` le sont — en hérite,
            ce qu'expo-router annonçait route par route : « has no presentation
            option, so it is shown as a modal because a modal screen is below
            it ». La valeur reprend le rendu actuel, elle ne le change pas. */}
        {/* Le même en-tête transparent que la fiche d'une sortie, pour la même
            raison : l'écran le basculait de `false` à `true` (T2-A 3.3). */}
        <Stack.Screen
          name="(places)/[id]"
          options={{
            presentation: 'card',
            headerShown: true,
            headerTransparent: true,
            headerStyle: { backgroundColor: 'transparent' },
            headerTintColor: '#FFFFFF',
            headerTitle: '',
            headerLeft: () => (
              <TouchableOpacity
                onPress={() => router.back()}
                className="ml-4 bg-black/50 w-10 h-10 rounded-full items-center justify-center"
                accessibilityRole="button"
                accessibilityLabel={translate('common.back')}
              >
                <Ionicons name="arrow-back" size={24} color="#FFFFFF" />
              </TouchableOpacity>
            ),
          }}
        />
        {/* L'en-tête transparent de la fiche d'une sortie, fixé une fois ici.
            L'écran le basculait de `false` à `true` entre son chargement et son
            affichage, ce qui le remontait (T2-A 3.1). */}
        <Stack.Screen
          name="(events)/[id]"
          options={{
            presentation: 'card',
            headerShown: true,
            headerTransparent: true,
            headerStyle: { backgroundColor: 'transparent' },
            headerTintColor: '#FFFFFF',
            headerTitle: '',
            headerLeft: () => (
              <TouchableOpacity
                onPress={() => router.back()}
                className="ml-4 bg-black/50 w-10 h-10 rounded-full items-center justify-center"
                accessibilityRole="button"
                accessibilityLabel={translate('common.back')}
              >
                <Ionicons name="arrow-back" size={24} color="#FFFFFF" />
              </TouchableOpacity>
            ),
          }}
        />
        <Stack.Screen name="(events)/[id]/tickets" options={{ presentation: 'card' }} />
        <Stack.Screen name="(events)/[id]/checkout" options={{ presentation: 'card' }} />
        <Stack.Screen name="(experiences)/[id]" options={{ presentation: 'card' }} />
        <Stack.Screen name="(explore)/events" options={{ presentation: 'card' }} />
        <Stack.Screen name="(explore)/experiences" options={{ presentation: 'card' }} />
        <Stack.Screen name="(explore)/places" options={{ presentation: 'card' }} />
        <Stack.Screen name="(explore)/search" options={{ presentation: 'card' }} />
        <Stack.Screen name="(explore)/map" options={{ presentation: 'card' }} />
        {/* C6 R2. L'ecran de trajet, ouvert depuis la carte des lieux, la fiche
            d'un lieu, la fiche d'une sortie et la creation de sortie. Il
            remplace l'ouverture de Google Maps ou d'Apple Maps : l'itineraire
            reste dans YeYamo. */}
        <Stack.Screen name="(maps)/route" options={{ animation: 'slide_from_right', presentation: 'card' }} />
        <Stack.Screen name="(explore)/preferences" options={{ presentation: 'card' }} />
        <Stack.Screen name="(explore)/adventure" options={{ presentation: 'card' }} />
        <Stack.Screen name="(explore)/adventure-plan" options={{ presentation: 'card' }} />
        <Stack.Screen name="(create)" options={{ headerShown: false, presentation: 'card' }} />
        {/* C5 K1.2. Le groupe a desormais son propre layout, qui porte le
            garde de creation. Les huit ecrans etaient declares un a un ici,
            ce qui n'etait possible QUE sans layout de groupe. Les
            presentations modales ont suivi dans ce layout. */}
        <Stack.Screen name="(partner)" />
        {/* C3 M1.2. Le groupe a desormais son propre layout, qui porte le garde
            de l'espace partenaire. Les trente-trois ecrans etaient declares un a un
            ici, ce qui n'etait possible QUE sans layout de groupe : avec un layout,
            c'est le groupe entier qui est un ecran de cette pile. Meme forme que
            `(create)`, `(social-graph)` et `(profile)`. */}
        <Stack.Screen name="(partner-dashboard)" />
        <Stack.Screen name="(offers)/index" options={{ presentation: 'card' }} />
        <Stack.Screen name="(offers)/[id]" options={{ presentation: 'card' }} />
        <Stack.Screen name="(offers)/[id]/book" options={{ presentation: 'card' }} />
        <Stack.Screen name="(bookings)/reservation/[id]" options={{ presentation: 'card' }} />
        <Stack.Screen name="(social-graph)" options={{ presentation: 'card' }} />
        <Stack.Screen name="(collections)" options={{ presentation: 'card' }} />
        <Stack.Screen name="(profile)" options={{ headerShown: false, presentation: 'card' }} />
        <Stack.Screen name="+not-found" options={{ presentation: 'card' }} />
      </Stack>
      </View>
      <OfflineBanner />
    </ThemeProvider>
  );
}
