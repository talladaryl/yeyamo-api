/**
 * T1, règle 3 — qui gagne, du choix fait avant la connexion ou de la langue du
 * profil.
 *
 * <p>La règle : un choix fait sur l'écran d'avant connexion PENDANT cette visite
 * gagne, et il est envoyé au profil. Sans ce choix, la langue du profil
 * s'applique.</p>
 *
 * <p>Le piège que ce test ferme : un profil qui ne dit RIEN ne doit pas écraser
 * un choix déjà stocké. `fromServerLanguage(undefined)` rend `'fr'` par sécurité
 * — ce qui est juste pour afficher, mais faux pour décider — et appliquer ce
 * `'fr'` ferait perdre l'anglais de l'utilisateur.</p>
 *
 * Exécution :  node scripts/tests/_test_auth_screen_choice_wins_over_profile.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner, memory } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('AuthScreenChoiceWinsOverProfileTest');

const STORE = path.join(PROJECT_ROOT, 'src/features/language/language.store.ts');
const MAPPING = path.join(PROJECT_ROOT, 'src/features/language/language.mapping.ts');

function freshStore() {
  memory.clear();
  delete require.cache[require.resolve(STORE)];
  return require(STORE);
}

scenario('Sans choix, la langue du profil s’applique', async (check) => {
  const { useLanguageStore } = freshStore();
  await useLanguageStore.getState().hydrateLanguage();

  await useLanguageStore.getState().applyProfileLanguage('ENGLISH');

  check('le profil impose l’anglais', useLanguageStore.getState().language === 'en');
  check('et l’origine devient « profile »', useLanguageStore.getState().origin === 'profile');
});

scenario('Avec un choix d’avant connexion, ce choix gagne et PART au profil', async (check) => {
  const { useLanguageStore, setProfileLanguageWriter } = freshStore();
  await useLanguageStore.getState().hydrateLanguage();
  const pushed = [];
  setProfileLanguageWriter(async (language) => { pushed.push(language); });

  await useLanguageStore.getState().setLanguage('en', 'auth-screen');
  // Le serveur dit l'inverse : il ne doit pas l'emporter.
  await useLanguageStore.getState().applyProfileLanguage('FRENCH');

  check('la langue reste celle choisie', useLanguageStore.getState().language === 'en');
  check('le profil n’a pas écrasé le choix', useLanguageStore.getState().origin === 'auth-screen');
  check('et le choix a été poussé au profil', pushed.length === 1 && pushed[0] === 'en',
    pushed.join(','));
  setProfileLanguageWriter(null);
});

scenario('Un profil muet ne touche à rien', async (check) => {
  const { useLanguageStore } = freshStore();
  await useLanguageStore.getState().hydrateLanguage();
  await useLanguageStore.getState().setLanguage('en', 'settings');

  for (const silence of [undefined, null, '', 'SPANISH', 42]) {
    await useLanguageStore.getState().applyProfileLanguage(silence);
    check(`« ${String(silence)} » laisse l’anglais en place`,
      useLanguageStore.getState().language === 'en');
  }
});

scenario('Un échec serveur n’empêche pas la langue de s’appliquer', async (check) => {
  const { useLanguageStore, setProfileLanguageWriter } = freshStore();
  await useLanguageStore.getState().hydrateLanguage();
  setProfileLanguageWriter(async () => { throw new Error('502'); });

  await useLanguageStore.getState().setLanguage('en', 'settings');

  check('la langue est appliquée malgré l’échec', useLanguageStore.getState().language === 'en');
  check('et la reprise est marquée', useLanguageStore.getState().pendingProfileSync === true);
  check('elle est persistée pour la prochaine ouverture',
    memory.get('yeyamo-app-language-pending-sync-v1') === '1');
  setProfileLanguageWriter(null);
});

scenario('La reprise est rejouée à l’ouverture suivante', async (check) => {
  const { useLanguageStore, setProfileLanguageWriter } = freshStore();
  await useLanguageStore.getState().hydrateLanguage();
  setProfileLanguageWriter(async () => { throw new Error('502'); });
  await useLanguageStore.getState().setLanguage('en', 'settings');
  setProfileLanguageWriter(null);

  delete require.cache[require.resolve(STORE)];
  const reopened = require(STORE);
  const pushed = [];
  reopened.setProfileLanguageWriter(async (language) => { pushed.push(language); });

  await reopened.useLanguageStore.getState().hydrateLanguage();

  check('la synchronisation est retentée', pushed.length === 1 && pushed[0] === 'en', pushed.join(','));
  check('et la marque est levée',
    reopened.useLanguageStore.getState().pendingProfileSync === false);
  reopened.setProfileLanguageWriter(null);
});

scenario('La correspondance avec le serveur vit à UN seul endroit', (check) => {
  const { toServerLanguage, fromServerLanguage, isServerLanguage, fromDeviceLocale } = require(MAPPING);

  check('fr donne FRENCH', toServerLanguage('fr') === 'FRENCH');
  check('en donne ENGLISH', toServerLanguage('en') === 'ENGLISH');
  check('FRENCH donne fr', fromServerLanguage('FRENCH') === 'fr');
  check('ENGLISH donne en', fromServerLanguage('ENGLISH') === 'en');
  /*
   * Une valeur inconnue rend le français plutôt que de planter : l'énumération
   * du serveur peut grandir sans que le mobile soit redéployé.
   */
  check('une valeur inconnue donne fr', fromServerLanguage('KLINGON') === 'fr');
  check('et elle n’est pas reconnue comme une langue serveur',
    isServerLanguage('KLINGON') === false && isServerLanguage('ENGLISH') === true);
  check('la casse du serveur est tolérée', fromServerLanguage('english') === 'en');
  check('la locale du téléphone suit la règle des deux lettres',
    fromDeviceLocale('en-GB') === 'en' && fromDeviceLocale('fr-CM') === 'fr');
});

runAll();
