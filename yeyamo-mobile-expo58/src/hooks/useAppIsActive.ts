import { useEffect, useState } from 'react';
import { AppState } from 'react-native';

/**
 * `AppState.currentState` vaut `'unknown'` au tout premier rendu sur iOS, et son
 * type est `string | null | undefined` dans cette version de React Native. Le
 * traiter comme l'arriere-plan empecherait toute lecture video jusqu'au premier
 * evenement `change`, qui peut ne jamais arriver si l'utilisateur ne quitte pas
 * l'application.
 */
function isForeground(state: string | null | undefined): boolean {
  return state === 'active' || state === 'unknown';
}

/** true tant que l'application est au premier plan (AppState === 'active'). */
export function useAppIsActive(): boolean {
  const [appIsActive, setAppIsActive] = useState(() => isForeground(AppState.currentState));

  useEffect(() => {
    // L'etat a pu changer entre le premier rendu et cet abonnement.
    setAppIsActive(isForeground(AppState.currentState));
    const subscription = AppState.addEventListener('change', (state) => {
      setAppIsActive(isForeground(state));
    });
    return () => subscription.remove();
  }, []);

  return appIsActive;
}
