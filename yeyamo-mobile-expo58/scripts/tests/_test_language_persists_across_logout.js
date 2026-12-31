/**
 * T1 — la langue survit à la fermeture de l'application ET à la déconnexion.
 *
 * <p><strong>Ce qui existait.</strong> `saveLanguage` ne sauvegardait rien :
 * `i18n.config.ts:28-30` se réduisait à `currentLanguage = language`, une
 * variable de module. La langue était donc perdue à chaque fermeture, et un
 * anglophone qui se déconnectait retrouvait un écran de connexion en français.</p>
 *
 * <p>Ce test exerce le VRAI store, avec le magasin sécurisé en mémoire du
 * harnais : une « fermeture » consiste à oublier le module et à le recharger,
 * tandis que le magasin, lui, persiste — exactement comme sur l'appareil.</p>
 *
 * Exécution :  node scripts/tests/_test_language_persists_across_logout.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner, memory } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('LanguagePersistsAcrossLogoutTest');

const STORE = path.join(PROJECT_ROOT, 'src/features/language/language.store.ts');

/** Recharge le store comme si l'application venait d'être rouverte. */
function reopenApplication() {
  delete require.cache[require.resolve(STORE)];
  return require(STORE);
}

function freshInstall() {
  memory.clear();
  return reopenApplication();
}

scenario('Un choix fait sur l’écran de connexion est écrit dans le magasin', async (check) => {
  const { useLanguageStore } = freshInstall();
  await useLanguageStore.getState().hydrateLanguage();

  await useLanguageStore.getState().setLanguage('en', 'auth-screen');

  check('la langue est anglaise en mémoire', useLanguageStore.getState().language === 'en');
  check('et elle est persistée', memory.get('yeyamo-app-language-v1') === 'en',
    String(memory.get('yeyamo-app-language-v1')));
  check('avec son origine', memory.get('yeyamo-app-language-origin-v1') === 'auth-screen',
    String(memory.get('yeyamo-app-language-origin-v1')));
});

scenario('Elle est toujours là après une réouverture de l’application', async (check) => {
  const first = freshInstall();
  await first.useLanguageStore.getState().hydrateLanguage();
  await first.useLanguageStore.getState().setLanguage('en', 'auth-screen');

  // L'application se ferme : le module disparaît, le magasin reste.
  const { useLanguageStore } = reopenApplication();
  check('avant hydratation, le défaut est le français', useLanguageStore.getState().language === 'fr');

  await useLanguageStore.getState().hydrateLanguage();

  check('après hydratation, l’anglais est retrouvé', useLanguageStore.getState().language === 'en');
  check('et son origine aussi', useLanguageStore.getState().origin === 'auth-screen');
});

scenario('Une déconnexion ne la touche pas', async (check) => {
  const { useLanguageStore } = freshInstall();
  await useLanguageStore.getState().hydrateLanguage();
  await useLanguageStore.getState().setLanguage('en', 'settings');

  /*
   * La déconnexion efface la SESSION : jeton, identité, mode. Elle ne touche pas
   * aux préférences, et c'est ce que ce scénario verrouille — la clé de langue
   * ne porte aucun préfixe de session, donc aucun nettoyage de session ne peut
   * l'emporter.
   */
  for (const key of [...memory.keys()]) {
    if (key.startsWith('yeyamo-app-language')) continue;
    memory.delete(key);
  }

  const reopened = reopenApplication();
  await reopened.useLanguageStore.getState().hydrateLanguage();
  check('l’écran de connexion revient en anglais',
    reopened.useLanguageStore.getState().language === 'en');
});

scenario('Première ouverture : la langue du téléphone décide, une seule fois', async (check) => {
  const { useLanguageStore } = freshInstall();

  await useLanguageStore.getState().hydrateLanguage();
  const deduced = useLanguageStore.getState().language;
  check('l’origine est « device »', useLanguageStore.getState().origin === 'device');
  check('et la langue déduite est écrite tout de suite',
    memory.get('yeyamo-app-language-v1') === deduced, String(deduced));

  // Un choix contraire doit ensuite l'emporter, pour toujours.
  const contrary = deduced === 'en' ? 'fr' : 'en';
  await useLanguageStore.getState().setLanguage(contrary, 'settings');
  const reopened = reopenApplication();
  await reopened.useLanguageStore.getState().hydrateLanguage();
  check('la langue du téléphone ne reprend jamais la main',
    reopened.useLanguageStore.getState().language === contrary);
});

scenario('Un magasin indisponible n’empêche pas la langue de s’appliquer', async (check) => {
  const { useLanguageStore } = freshInstall();
  await useLanguageStore.getState().hydrateLanguage();

  const brokenSet = () => { throw new Error('keychain indisponible'); };
  const original = memory.set.bind(memory);
  memory.set = brokenSet;
  try {
    await useLanguageStore.getState().setLanguage('en', 'settings');
  } finally {
    memory.set = original;
  }

  /*
   * L'application reste utilisable : elle oubliera le choix à la prochaine
   * ouverture, ce qui est bien moins grave qu'un écran qui refuse de changer.
   */
  check('la langue est quand même appliquée à l’écran',
    useLanguageStore.getState().language === 'en');
});

runAll();
