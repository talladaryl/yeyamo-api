/**
 * C1 S1 — verification des scenarios obligatoires de la gestion du 401.
 *
 * Pourquoi ce fichier et pas un test jest : jest n'est pas installe dans ce
 * projet (ni `jest`, ni `jest-expo`, ni `react-test-renderer`, ni script `test`
 * dans package.json). L'installer la veille du test ferme toucherait
 * package.json, le lockfile et la matrice de versions d'Expo SDK 58 -- un risque
 * sur le build `preview` pour un gain de confort. Les scenarios a a e exiges sont
 * donc executes ici contre le VRAI `src/services/api/client.ts`, charge par
 * sucrase (voir `_test_bootstrap.js`).
 *
 * Ce n'est pas un test de facade : l'intercepteur reel tourne, le verrou de
 * rafraichissement reel est partage, les traces reelles sont lues. La mutation
 * du filtre de statut sur l'echec de refresh fait bien tomber le scenario f.
 *
 * Execution :  node _test_auth_401.js        (code de sortie 1 si un cas echoue)
 */

'use strict';

const {
  axios, client, apiClient, memory, KEYS,
  traces, allTraces, traced, ok, failure, networkFailure, later, bearerOf,
  createRunner, settled,
} = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

// ─── Transports pilotes ──────────────────────────────────────────────────────
const businessCalls = [];
const refreshCalls = [];
let businessHandler = null;
let refreshHandler = null;

apiClient.defaults.adapter = async (config) => {
  businessCalls.push({ url: config.url, bearer: bearerOf(config) });
  await later();
  return businessHandler(config);
};

axios.defaults.adapter = async (config) => {
  refreshCalls.push({ url: config.url });
  await later();
  return refreshHandler(config);
};

const logoutHandlerCalls = { count: 0 };
client.registerUnauthenticatedHandler(() => { logoutHandlerCalls.count += 1; });

function newSession({ access = 'a0', refresh = 'r0', mode = 'backend' } = {}) {
  memory.clear();
  if (access) memory.set(KEYS.AUTH_TOKEN, access);
  if (refresh) memory.set(KEYS.REFRESH_TOKEN, refresh);
  if (mode) memory.set(KEYS.SESSION_MODE, mode);
  client.invalidatePendingRefresh();
  client.resetUnauthenticatedSessionHandler();
  traces.length = 0;
  businessCalls.length = 0;
  refreshCalls.length = 0;
  logoutHandlerCalls.count = 0;
}

/** Un jeton d'acces non expire, pour distinguer « 401 » de « jeton perime ». */
function unexpiredJwt(subject) {
  const encode = (value) => Buffer.from(JSON.stringify(value)).toString('base64url');
  const claims = { sub: subject, exp: Math.floor(Date.now() / 1000) + 3600 };
  return `${encode({ alg: 'HS256', typ: 'JWT' })}.${encode(claims)}.signature`;
}

const sessionKept = () => memory.has(KEYS.AUTH_TOKEN) && memory.has(KEYS.SESSION_MODE);
const noLogout = () => traced('SESSION_LOGOUT').length === 0 && logoutHandlerCalls.count === 0;

// ─── Scenarios ───────────────────────────────────────────────────────────────
scenario('a. trois requetes en 401 : UN seul rafraichissement, trois nouvelles tentatives', async (check) => {
  newSession();
  businessHandler = (config) => (bearerOf(config) === 'a0' ? failure(config, 401) : ok(config));
  refreshHandler = (config) => ok(config, { accessToken: 'a1', refreshToken: 'r1' });

  const results = await Promise.all(['/posts/me', '/profile', '/feed'].map((url) => settled(apiClient.get(url))));

  check('les trois requetes aboutissent', results.every((r) => r.status === 'fulfilled'),
    `${results.filter((r) => r.status === 'rejected').length} rejet(s)`);
  check('un seul appel a /auth/refresh', refreshCalls.length === 1, `${refreshCalls.length} appel(s)`);
  check('trois nouvelles tentatives portent le nouveau jeton',
    businessCalls.filter((c) => c.bearer === 'a1').length === 3,
    JSON.stringify(businessCalls.map((c) => c.bearer)));
  check('aucune deconnexion', noLogout());
  check('la session est conservee', sessionKept());
});

scenario('b. 401 sur un jeton NON expire : rafraichissement tente, aucune deconnexion', async (check) => {
  const valid = unexpiredJwt('42');
  newSession({ access: valid });
  businessHandler = (config) => (bearerOf(config) === valid ? failure(config, 401) : ok(config));
  refreshHandler = (config) => ok(config, { accessToken: 'a1', refreshToken: 'r1' });

  const result = await settled(apiClient.get('/posts/me'));

  check('la requete aboutit apres rafraichissement', result.status === 'fulfilled');
  check('le rafraichissement a bien ete tente', refreshCalls.length === 1, `${refreshCalls.length} appel(s)`);
  check('aucune deconnexion immediate', noLogout());
  check('la session est conservee', sessionKept());
});

scenario('c. le rafraichissement repond 401 : deconnexion, raison REFRESH_REJECTED', async (check) => {
  newSession();
  businessHandler = (config) => failure(config, 401);
  refreshHandler = (config) => failure(config, 401, { message: 'invalid refresh token' });

  const result = await settled(apiClient.get('/posts/me'));

  check('la requete echoue', result.status === 'rejected');
  check('une seule deconnexion', traced('SESSION_LOGOUT').length === 1, JSON.stringify(traced('SESSION_LOGOUT')));
  check('la raison est REFRESH_REJECTED', traced('"reason":"REFRESH_REJECTED"').length === 1,
    JSON.stringify(traced('SESSION_LOGOUT')));
  check('le gestionnaire de session a ete appele une fois', logoutHandlerCalls.count === 1, String(logoutHandlerCalls.count));
  check('les jetons sont effaces', !memory.has(KEYS.AUTH_TOKEN) && !memory.has(KEYS.REFRESH_TOKEN));
});

scenario('d. requete rejouee et de nouveau 401 : aucune deconnexion', async (check) => {
  newSession();
  businessHandler = (config) => failure(config, 401);
  refreshHandler = (config) => ok(config, { accessToken: 'a1', refreshToken: 'r1' });

  const result = await settled(apiClient.get('/posts/me'));

  check('la requete echoue', result.status === 'rejected');
  check('un seul rafraichissement', refreshCalls.length === 1, `${refreshCalls.length} appel(s)`);
  check('deux tentatives metier, pas plus', businessCalls.length === 2, `${businessCalls.length} tentative(s)`);
  check('le rejet apres rejeu est trace', traced('AUTH_REQUEST_REJECTED_AFTER_REFRESH').length === 1);
  check('aucun jeton dans la trace du rejeu',
    traced('AUTH_REQUEST_REJECTED_AFTER_REFRESH').every((line) => !line.includes('a1') && !line.includes('Bearer')),
    JSON.stringify(traced('AUTH_REQUEST_REJECTED_AFTER_REFRESH')));
  check('aucune deconnexion', noLogout());
  check('la session est conservee', sessionKept());
});

scenario('e. 503 et erreur reseau : aucune deconnexion, aucun rafraichissement', async (check) => {
  newSession();
  businessHandler = (config) => (config.url === '/feed' ? networkFailure(config) : failure(config, 503));
  refreshHandler = (config) => ok(config, { accessToken: 'a1', refreshToken: 'r1' });

  const unavailable = await settled(apiClient.get('/posts/me'));
  const offline = await settled(apiClient.get('/feed'));

  check('le 503 echoue sans plus', unavailable.status === 'rejected');
  check('l\'erreur reseau echoue sans plus', offline.status === 'rejected');
  check('aucun rafraichissement', refreshCalls.length === 0, `${refreshCalls.length} appel(s)`);
  check('aucune deconnexion', noLogout());
  check('la session est conservee', sessionKept());
});

scenario('f. le rafraichissement tombe en 503 : aucune deconnexion (la session reste)', async (check) => {
  newSession();
  businessHandler = (config) => failure(config, 401);
  refreshHandler = (config) => failure(config, 503);

  const result = await settled(apiClient.get('/posts/me'));

  check('la requete echoue', result.status === 'rejected');
  check('le rafraichissement a ete tente', refreshCalls.length === 1);
  check('aucune deconnexion', noLogout());
  check('la session est conservee', sessionKept());
});

scenario('g. session invitee (aucun mode backend) : ni rafraichissement ni deconnexion', async (check) => {
  newSession({ access: null, refresh: null, mode: null });
  businessHandler = (config) => failure(config, 401);
  refreshHandler = (config) => ok(config, { accessToken: 'a1', refreshToken: 'r1' });

  const result = await settled(apiClient.get('/posts/me'));

  check('la requete echoue', result.status === 'rejected');
  check('aucun rafraichissement', refreshCalls.length === 0, `${refreshCalls.length} appel(s)`);
  check('aucune deconnexion', noLogout());
});

scenario('h. session serveur sans jeton de rafraichissement : raison NO_REFRESH_TOKEN', async (check) => {
  newSession({ refresh: null });
  businessHandler = (config) => failure(config, 401);
  refreshHandler = (config) => ok(config, { accessToken: 'a1', refreshToken: 'r1' });

  const result = await settled(apiClient.get('/posts/me'));

  check('la requete echoue', result.status === 'rejected');
  check('aucun appel a /auth/refresh', refreshCalls.length === 0, `${refreshCalls.length} appel(s)`);
  check('la raison est NO_REFRESH_TOKEN', traced('"reason":"NO_REFRESH_TOKEN"').length === 1,
    JSON.stringify(traced('SESSION_LOGOUT')));
});

scenario('i. C2 F2 : TERMINAL_401 n\'arrive JAMAIS sans refus de rafraichissement', async (check) => {
  // La regle : aucune deconnexion forcee sans refresh refuse (401/403 sur
  // /auth/refresh), sans jeton de rafraichissement absent, ou sans action de
  // l'utilisateur. Le gestionnaire branche par `_layout.tsx` -- celui qui pose
  // TERMINAL_401 -- ne doit donc pas etre appele dans les quatre cas ci-dessous.
  const cases = [
    ['503 sur la requete metier', (config) => failure(config, 503), (config) => ok(config, { accessToken: 'a1', refreshToken: 'r1' })],
    ['erreur reseau sur la requete metier', (config) => networkFailure(config), (config) => ok(config, { accessToken: 'a1', refreshToken: 'r1' })],
    ['401 rejoue apres un rafraichissement reussi', (config) => failure(config, 401), (config) => ok(config, { accessToken: 'a1', refreshToken: 'r1' })],
    ['rafraichissement en 503', (config) => failure(config, 401), (config) => failure(config, 503)],
    ['rafraichissement en panne reseau', (config) => failure(config, 401), (config) => networkFailure(config)],
    ['rafraichissement en 500', (config) => failure(config, 401), (config) => failure(config, 500)],
  ];

  for (const [label, business, refresh] of cases) {
    newSession();
    businessHandler = business;
    refreshHandler = refresh;
    await settled(apiClient.get('/posts/me'));
    check(`aucun TERMINAL_401 : ${label}`, logoutHandlerCalls.count === 0 && noLogout(),
      `${logoutHandlerCalls.count} appel(s) au gestionnaire, traces ${JSON.stringify(traced('SESSION_LOGOUT'))}`);
    check(`la session survit : ${label}`, sessionKept());
  }

  // Et le contre-exemple : un refus franc, lui, DOIT conclure.
  newSession();
  businessHandler = (config) => failure(config, 401);
  refreshHandler = (config) => failure(config, 403);
  await settled(apiClient.get('/posts/me'));
  check('un rafraichissement refuse en 403 deconnecte bien', logoutHandlerCalls.count === 1,
    String(logoutHandlerCalls.count));
  check('et la raison est REFRESH_REJECTED', traced('"reason":"REFRESH_REJECTED"').length === 1,
    JSON.stringify(traced('SESSION_LOGOUT')));
});

runAll((check) => {
  // Aucune trace de toute la session ne doit porter de jeton ni d'adresse e-mail.
  const leaking = allTraces.filter((line) => /Bearer |@[a-z0-9.-]+\.[a-z]{2,}/i.test(line));
  check('aucun jeton ni e-mail dans les traces', leaking.length === 0, JSON.stringify(leaking));
});
