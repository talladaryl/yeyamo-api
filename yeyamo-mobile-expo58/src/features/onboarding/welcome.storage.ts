import * as SecureStore from 'expo-secure-store';

/**
 * Le message de bienvenue a-t-il deja ete montre a cette personne, sur cet appareil ?
 *
 * <p>C1 S5. Une cle par utilisateur, car deux comptes sur le meme telephone doivent
 * chacun voir le message une fois. Le prefixe est volontairement HORS de
 * `secureStore.KEYS` : `clearAuthSession()` et `clearAll()` ne parcourent que cette
 * table, donc se deconnecter -- ou se reconnecter -- ne fait pas reapparaitre le
 * message. Seule une desinstallation l'efface.</p>
 *
 * <p>Le projet n'embarque pas AsyncStorage ; `expo-secure-store` est le magasin
 * d'appareil deja utilise pour le meme usage (`HAS_SEEN_ONBOARDING`). Aucune
 * dependance ajoutee. Les cles de `expo-secure-store` acceptent les points.</p>
 */
const PREFIX = 'yeyamo.welcome.shown.';

const keyFor = (userId: string) => `${PREFIX}${userId}`;

export async function hasSeenWelcome(userId: string): Promise<boolean> {
  if (!userId) return true;
  try {
    return (await SecureStore.getItemAsync(keyFor(userId))) === 'true';
  } catch {
    // Un magasin indisponible ne doit pas bloquer le fil : on s'abstient d'afficher.
    return true;
  }
}

export async function markWelcomeSeen(userId: string): Promise<void> {
  if (!userId) return;
  try {
    await SecureStore.setItemAsync(keyFor(userId), 'true');
  } catch {
    // Au pire le message reapparaitra au prochain lancement : rien a interrompre.
  }
}

/**
 * Le prenom affiche : le premier mot du nom d'affichage.
 *
 * <p>Rend `null` quand il n'y a rien d'affichable -- l'appelant utilise alors
 * « Bienvenue sur YeYamo », sans trou ni virgule orpheline. Jamais l'adresse
 * e-mail, ni le nom d'utilisateur technique.</p>
 */
export function firstNameOf(displayName: string | null | undefined): string | null {
  const first = (displayName ?? '').trim().split(/\s+/)[0] ?? '';
  return first && !first.includes('@') ? first : null;
}
