/**
 * C3 M6 — après une déconnexion, aucune requête authentifiée ne part.
 *
 * <p>Tourne contre le VRAI intercepteur de `services/api/client.ts` : le
 * transport est remplacé par un adaptateur qui ENREGISTRE chaque requête
 * réellement émise. Ce qui est vérifié n'est donc pas une intention, c'est la
 * liste des requêtes sorties.</p>
 *
 * <p>Le défaut mesuré par Daryl : après `SESSION_LOGOUT` (USER_ACTION),
 * `/posts/me`, `/discovery/trending` cinq fois et `/users/social/stats`
 * partaient encore, toutes en 401 — le jeton venait d'être effacé, et les écrans
 * encore montés relançaient leurs requêtes.</p>
 *
 * Exécution :  node scripts/tests/_test_logout_silence.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const {
  apiClient, client, secureStore, KEYS, createRunner, ok, traced, allTraces,
} = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

/** Les requêtes réellement sorties, dans l'ordre. */
let sent = [];

apiClient.defaults.adapter = (config) => {
  sent.push({ url: config.url, authorized: Boolean(bearer(config)) });
  return Promise.resolve(ok(config, {}));
};

function bearer(config) {
  const headers = config.headers;
  const raw = typeof headers?.get === 'function' ? headers.get('Authorization') : headers?.Authorization;
  return typeof raw === 'string' && raw.startsWith('Bearer ') ? raw.slice(7) : null;
}

/** Les requêtes que les écrans encore montés relancent après une déconnexion. */
const AFTER_LOGOUT = ['/posts/me', '/discovery/trending', '/users/social/stats'];

async function settled(promise) {
  try { return { status: 'fulfilled', value: await promise }; }
  catch (error) { return { status: 'rejected', error }; }
}

// ─── Scénarios ───────────────────────────────────────────────────────────────
scenario('1. session ouverte : les requêtes partent, avec le jeton', async (check) => {
  sent = [];
  await secureStore.set(KEYS.AUTH_TOKEN, 'jeton-valide');

  for (const url of AFTER_LOGOUT) await settled(apiClient.get(url));

  check('les trois sont parties', sent.length === 3, JSON.stringify(sent.map((r) => r.url)));
  check('toutes portaient le jeton', sent.every((request) => request.authorized), JSON.stringify(sent));
});

scenario('2. après la fermeture : AUCUNE requête authentifiée ne part', async (check) => {
  sent = [];
  // Ce que fait `clearLocalSession` : fermer, PUIS effacer le jeton.
  client.markSessionClosed();
  await secureStore.clearAuthSession();

  const outcomes = [];
  for (const url of AFTER_LOGOUT) outcomes.push(await settled(apiClient.get(url)));
  // Et les cinq répétitions de `/discovery/trending` que Daryl a mesurées.
  for (let index = 0; index < 5; index += 1) outcomes.push(await settled(apiClient.get('/discovery/trending')));

  check('zéro requête sortie', sent.length === 0, JSON.stringify(sent.map((r) => r.url)));
  check('chacune est refusée localement', outcomes.every((o) => o.status === 'rejected'), String(outcomes.length));
  check('et refusée avec un code nommé, pas avec un 401',
    outcomes.every((o) => o.error && o.error.code === client.SESSION_CLOSED_CODE),
    JSON.stringify(outcomes.map((o) => o.error && o.error.code)));
  check('huit refus, autant que de tentatives', outcomes.length === 8, String(outcomes.length));
});

scenario('3. les requêtes PUBLIQUES passent encore : la connexion reste possible', async (check) => {
  sent = [];
  client.markSessionClosed();
  await secureStore.clearAuthSession();

  await settled(apiClient.post('/auth/login', { email: 'x', password: 'y' }));
  await settled(apiClient.post('/auth/register', {}));
  await settled(apiClient.get('/countries/available'));

  check('les trois sont parties', sent.length === 3, JSON.stringify(sent.map((r) => r.url)));
  check('aucune ne portait de jeton', sent.every((request) => !request.authorized), JSON.stringify(sent));
});

scenario('4. une nouvelle connexion rouvre la porte, sans appel dédié', async (check) => {
  sent = [];
  client.markSessionClosed();
  await secureStore.clearAuthSession();
  check('fermée : rien ne part', (await settled(apiClient.get('/posts/me'))).status === 'rejected');
  check('vraiment rien', sent.length === 0, JSON.stringify(sent));

  // Ce que fait `persistSession` : poser le jeton. Rien d'autre.
  await secureStore.set(KEYS.AUTH_TOKEN, 'jeton-neuf');
  const after = await settled(apiClient.get('/posts/me'));

  check('la requête part de nouveau', after.status === 'fulfilled', JSON.stringify(after.error && after.error.code));
  check('elle porte le nouveau jeton', sent.length === 1 && sent[0].authorized, JSON.stringify(sent));
});

scenario('5. jamais connecté : le fil public reste lisible', async (check) => {
  // Le drapeau n'a jamais été posé dans cette situation : une personne qui n'a
  // pas encore de compte doit pouvoir lire. C'est pourquoi le garde est un
  // drapeau et non la seule absence de jeton.
  sent = [];
  await secureStore.set(KEYS.AUTH_TOKEN, 'jeton-pour-rouvrir');
  await settled(apiClient.get('/posts/me'));
  check('la porte est rouverte par le jeton', sent.length === 1);

  sent = [];
  await secureStore.clearAuthSession();
  const guest = await settled(apiClient.get('/public/feed'));
  check('un invité lit le fil public', guest.status === 'fulfilled', JSON.stringify(guest.error && guest.error.code));
  check('sans jeton', sent.length === 1 && !sent[0].authorized, JSON.stringify(sent));
});

runAll((check) => {
  check('aucune trace ne porte un jeton en clair',
    !allTraces.some((line) => line.includes('Bearer ')),
    allTraces.filter((line) => line.includes('Bearer ')).join(' | '));
  check('le blocage est tracé, pour qu\'il soit lisible en recette',
    allTraces.some((line) => line.includes('REQUEST_BLOCKED_AFTER_LOGOUT')),
    String(traced('REQUEST_BLOCKED_AFTER_LOGOUT').length));
});
