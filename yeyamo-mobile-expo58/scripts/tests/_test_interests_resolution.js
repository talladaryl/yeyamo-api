/**
 * C1 S2 — verification de la resolution des centres d'interet au demarrage.
 *
 * Le defaut corrige : en cas d'echec de `GET /users/me`, l'ancien
 * `markResolutionUnavailable()` posait `hasCompletedInterestSelection: true`.
 * L'application concluait donc, a la place du serveur, que la personne avait deja
 * choisi ses centres d'interet, et l'envoyait au fil -- ou, entre l'echec et le
 * minuteur du logo, sur un ecran blanc.
 *
 * Ce harnais tourne contre le VRAI magasin zustand `interests.store.ts` et la
 * vraie couche `interests.api` / `apiClient` (voir `_test_bootstrap.js`).
 * L'invariant verifie partout : un echec ne decide JAMAIS de
 * `hasCompletedInterestSelection`.
 *
 * Les trois essais attendent 1 s puis 2 s : un scenario d'echec complet dure
 * environ 3 s. Le script en compte quatre, donc ~13 s au total.
 *
 * Execution :  node _test_interests_resolution.js
 */

'use strict';

const path = require('path');
/** La racine du projet : ce fichier vit dans `scripts/tests/` (C2 F5). */
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const {
  apiClient, memory, KEYS, secureStore, traces, ok, failure, later,
  createRunner,
} = require('./_test_bootstrap');

const { useInterestsStore } = require(PROJECT_ROOT + '/src/features/interests/interests.store.ts');
const { useAuthStore } = require(PROJECT_ROOT + '/src/features/auth/auth.store.ts');

const { scenario, runAll } = createRunner();

const VIEWER = '42';
const apiCalls = [];
let handler = null;

apiClient.defaults.adapter = async (config) => {
  apiCalls.push(config.url);
  await later();
  return handler(config);
};

function newLaunch({ sessionMode = 'backend' } = {}) {
  memory.clear();
  memory.set(KEYS.AUTH_TOKEN, 'a0');
  memory.set(KEYS.REFRESH_TOKEN, 'r0');
  memory.set(KEYS.SESSION_MODE, sessionMode);
  useAuthStore.setState({ sessionMode });
  useInterestsStore.getState().reset();
  apiCalls.length = 0;
  traces.length = 0;
}

const store = () => useInterestsStore.getState();

/**
 * Les trois expressions de `_layout.tsx` (lignes 504-513), transcrites telles
 * quelles pour nommer l'ecran rendu a partir de l'etat du magasin.
 */
function renderedScreen({ isAuthenticated = true, eligible = true } = {}) {
  const { isServerResolved, resolutionFailed, hasCompletedInterestSelection } = store();
  const awaiting = isAuthenticated && eligible && !isServerResolved && !resolutionFailed;
  const unavailable = isAuthenticated && eligible && !isServerResolved && resolutionFailed;
  if (awaiting) return 'SPLASH';
  if (unavailable) return 'ERREUR_REESSAYER';
  return hasCompletedInterestSelection ? 'FIL' : 'CHOIX_INTERETS';
}

// ─── Scenarios ───────────────────────────────────────────────────────────────
scenario('1. le serveur echoue trois fois : ecran d\'erreur, JAMAIS le fil', async (check) => {
  newLaunch();
  handler = (config) => failure(config, 503);

  await store().resolveFromServer(VIEWER);

  check('trois essais, pas plus', apiCalls.length === 3, `${apiCalls.length} appel(s) : ${apiCalls.join(', ')}`);
  check('l\'echec est marque', store().resolutionFailed === true);
  check('le serveur n\'est pas declare resolu', store().isServerResolved === false);
  check('AUCUNE conclusion sur le choix des interets',
    store().hasCompletedInterestSelection === false, 'hasCompletedInterestSelection a ete pose a true');
  check('l\'ecran rendu est l\'erreur avec « Reessayer »', renderedScreen() === 'ERREUR_REESSAYER', renderedScreen());
});

scenario('2. le serveur repond « pas encore choisi » : ecran des centres d\'interet', async (check) => {
  newLaunch();
  handler = (config) => ok(config, { interestCodes: [], interestsOnboardingCompleted: false });

  await store().resolveFromServer(VIEWER);

  check('un seul appel', apiCalls.length === 1, `${apiCalls.length} appel(s)`);
  check('le serveur est resolu', store().isServerResolved === true);
  check('aucun echec', store().resolutionFailed === false);
  check('le choix n\'est pas marque complet', store().hasCompletedInterestSelection === false);
  check('l\'ecran rendu est le choix des interets', renderedScreen() === 'CHOIX_INTERETS', renderedScreen());
});

scenario('3. le serveur repond « deja choisi » : le fil', async (check) => {
  newLaunch();
  handler = (config) => ok(config, { interestCodes: ['MUSIQUE', 'CUISINE'], interestsOnboardingCompleted: true });

  await store().resolveFromServer(VIEWER);

  check('un seul appel', apiCalls.length === 1, `${apiCalls.length} appel(s)`);
  check('le serveur est resolu', store().isServerResolved === true);
  check('le choix est marque complet', store().hasCompletedInterestSelection === true);
  check('les codes viennent du serveur',
    JSON.stringify(store().selectedInterestIds) === JSON.stringify(['MUSIQUE', 'CUISINE']),
    JSON.stringify(store().selectedInterestIds));
  check('l\'ecran rendu est le fil', renderedScreen() === 'FIL', renderedScreen());
});

scenario('4. « Reessayer » relance vraiment : attente, puis le fil', async (check) => {
  newLaunch();
  handler = (config) => failure(config, 503);

  await store().resolveFromServer(VIEWER);
  check('depart : ecran d\'erreur', renderedScreen() === 'ERREUR_REESSAYER', renderedScreen());

  const callsBefore = apiCalls.length;
  handler = (config) => ok(config, { interestCodes: ['CINEMA'], interestsOnboardingCompleted: true });

  // Ce que fait le bouton « Reessayer » de `_layout.tsx` (ligne 527).
  const retry = store().resolveFromServer(VIEWER);

  // Des le premier tour de boucle, l'ecran d'erreur doit avoir laisse la place a
  // l'attente : sinon la personne voit « Reessayer » sans aucun retour.
  await Promise.resolve();
  check('pendant le nouvel essai, l\'ecran repasse en attente', renderedScreen() === 'SPLASH', renderedScreen());

  await retry;

  check('le nouvel essai a bien appele le serveur', apiCalls.length === callsBefore + 1,
    `${apiCalls.length - callsBefore} appel(s)`);
  check('le serveur est resolu', store().isServerResolved === true);
  check('l\'echec est efface', store().resolutionFailed === false);
  check('l\'ecran rendu est le fil', renderedScreen() === 'FIL', renderedScreen());
});

scenario('5. hors ligne avec un cache du MEME compte : le cache sert, pas d\'erreur', async (check) => {
  newLaunch();
  await secureStore.set(KEYS.INTEREST_PROFILE, JSON.stringify({
    viewerId: VIEWER, interestCodes: ['LECTURE'], interestsOnboardingCompleted: true,
  }));
  handler = (config) => failure(config, 503);

  await store().resolveFromServer(VIEWER);

  check('un seul appel : le cache a repondu', apiCalls.length === 1, `${apiCalls.length} appel(s)`);
  check('le serveur est declare resolu par le cache', store().isServerResolved === true);
  check('aucun echec', store().resolutionFailed === false);
  check('l\'ecran rendu est le fil', renderedScreen() === 'FIL', renderedScreen());
});

scenario('6. hors ligne avec un cache d\'un AUTRE compte : le cache est ignore', async (check) => {
  newLaunch();
  await secureStore.set(KEYS.INTEREST_PROFILE, JSON.stringify({
    viewerId: '999', interestCodes: ['MUSIQUE'], interestsOnboardingCompleted: true,
  }));
  handler = (config) => failure(config, 503);

  await store().resolveFromServer(VIEWER);

  check('trois essais', apiCalls.length === 3, `${apiCalls.length} appel(s)`);
  check('l\'echec est marque', store().resolutionFailed === true);
  check('aucun interet de l\'autre compte n\'est charge',
    store().selectedInterestIds.length === 0, JSON.stringify(store().selectedInterestIds));
  check('AUCUNE conclusion sur le choix des interets', store().hasCompletedInterestSelection === false);
  check('l\'ecran rendu est l\'erreur avec « Reessayer »', renderedScreen() === 'ERREUR_REESSAYER', renderedScreen());
});

scenario('7. session de demonstration : resolue sans appel serveur', async (check) => {
  newLaunch({ sessionMode: 'demo-user' });
  handler = (config) => failure(config, 503);

  // Ce que fait `_layout.tsx` (ligne 188) quand le mode n'est pas `backend`.
  store().markLocalSessionResolved();

  check('aucun appel serveur', apiCalls.length === 0, `${apiCalls.length} appel(s)`);
  check('le magasin est resolu', store().isServerResolved === true);
  check('aucun echec', store().resolutionFailed === false);
  check('l\'ecran rendu est le fil', renderedScreen() === 'FIL', renderedScreen());
});

runAll((check) => {
  check('`markResolutionUnavailable` n\'existe plus dans le magasin',
    typeof store().markResolutionUnavailable === 'undefined');
});
