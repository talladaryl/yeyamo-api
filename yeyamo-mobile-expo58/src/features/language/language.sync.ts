import { apiGet, apiPatch } from '@/services/api/client';
import { setProfileLanguageWriter, useLanguageStore } from './language.store';
import { toServerLanguage, type AppLanguage } from './language.mapping';

/**
 * Le branchement entre le store de langue et le profil serveur (T1).
 *
 * <p>Separe du store pour que celui-ci reste testable sous Node : le store ne
 * connait que « ecrire, ou echouer », et c'est ici que vit la route.</p>
 *
 * <p><strong>La route, et pourquoi elle.</strong>
 * {@code PATCH /users/me/language}, avec le champ `language` ajoute en T1. Pas
 * {@code PUT /users/me} : cette derniere exige `displayName` et REMPLACE le
 * profil, donc une ecriture de langue y risquerait d'effacer la biographie,
 * l'avatar, ou une modification faite au meme moment depuis un autre
 * appareil.</p>
 */

export async function pushLanguageToProfile(language: AppLanguage): Promise<void> {
  // Seul `language` part : les deux autres champs de la requete sont absents,
  // donc les langues de CONTENU ne sont pas touchees.
  await apiPatch('/users/me/language', { language: toServerLanguage(language) });
}

/** Pose l'ecrivain une fois, au demarrage de l'application. */
export function installLanguageProfileSync(): void {
  setProfileLanguageWriter(pushLanguageToProfile);
}

/**
 * Ce qu'il faut faire de la langue a la connexion (regle 3).
 *
 * <p>Si l'utilisateur a choisi sa langue sur l'ecran d'avant connexion pendant
 * cette visite, ce choix GAGNE et part au profil. Sinon, la langue du profil
 * s'applique.</p>
 *
 * <p>Cette fonction ne rejette jamais : elle ne doit pas pouvoir faire echouer
 * une connexion. Le store avale deja l'echec reseau et marque la reprise.</p>
 */
export async function reconcileLanguageOnLogin(profileLanguage: unknown): Promise<void> {
  try {
    await useLanguageStore.getState().applyProfileLanguage(profileLanguage);
  } catch {
    console.info('LANGUAGE_RECONCILE_SKIPPED');
  }
}

/**
 * La langue du profil, lue juste apres l'ouverture de session.
 *
 * <p>`MyProfileResponse` la porte (`MyProfileResponse.java:17`), mais la reponse
 * de connexion, elle, ne la porte PAS : `AuthApiUser` n'a aucun champ de langue.
 * Il faut donc la lire une fois, apres que le jeton est pose.</p>
 */
async function readProfileLanguage(): Promise<unknown> {
  const profile = await apiGet<{ language?: unknown }>('/users/me');
  return profile?.language;
}

/**
 * La reconciliation apres une connexion ou une inscription (regles 3 et 4).
 *
 * <p>Appelee SANS attendre, et elle n'echoue jamais : une langue ne doit ni
 * retarder ni faire echouer l'ouverture de session.</p>
 *
 * <p>Quand l'utilisateur a choisi sa langue sur l'ecran d'avant connexion, on
 * n'a meme pas besoin de lire le profil : ce choix gagne, et il est pousse.
 * C'est aussi la voie de l'INSCRIPTION -- la langue courante est posee sur le
 * profil juste apres la creation du compte, parce que `POST /auth/register`
 * n'ecrit que `preferredLanguageCode`, la langue de CONTENU, et jamais celle de
 * l'interface.</p>
 */
export async function syncLanguageAfterSignIn(): Promise<void> {
  try {
    if (useLanguageStore.getState().origin === 'auth-screen') {
      await reconcileLanguageOnLogin(undefined);
      return;
    }
    await reconcileLanguageOnLogin(await readProfileLanguage());
  } catch {
    console.info('LANGUAGE_SIGN_IN_SYNC_SKIPPED');
  }
}
