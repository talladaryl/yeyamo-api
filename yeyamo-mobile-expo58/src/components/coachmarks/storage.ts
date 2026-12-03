import * as SecureStore from 'expo-secure-store';

/**
 * Le drapeau « ce guide a deja ete vu », par appareil (C2 G1).
 *
 * <p>La cle demandee est `yeyamo.coachmarks.feed.v1` et c'est bien celle qui est
 * posee. Le magasin, en revanche, est `expo-secure-store` et non AsyncStorage :
 * AsyncStorage n'est pas installe dans ce projet, et l'ajouter la veille d'un
 * build enfreindrait la regle « aucune nouvelle dependance sans justification ».
 * `expo-secure-store` est deja le magasin d'appareil du projet
 * (`HAS_SEEN_ONBOARDING`, puis `yeyamo.welcome.shown.*` en C1 S5), et il a la
 * meme propriete utile ici : la cle n'est PAS listee dans `secureStore.KEYS`,
 * donc ni `clearAuthSession()` ni `clearAll()` ne l'effacent a la deconnexion.</p>
 */
export async function hasSeenCoachMarks(storageKey: string): Promise<boolean> {
  try {
    return (await SecureStore.getItemAsync(storageKey)) === 'true';
  } catch {
    // Magasin indisponible : on s'abstient d'afficher plutot que d'insister.
    return true;
  }
}

export async function markCoachMarksSeen(storageKey: string): Promise<void> {
  try {
    await SecureStore.setItemAsync(storageKey, 'true');
  } catch {
    // Au pire le guide reapparaitra au prochain lancement : rien a interrompre.
  }
}

/** La cle du guide du fil, version 1. Changer de version remontre le guide. */
export const FEED_COACHMARKS_KEY = 'yeyamo.coachmarks.feed.v1';
