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

const { scenario, runAll } = createRunner('NoAuthenticatedRequestAfterLogoutTest');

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

/*
 * F6.4 — l'ORDRE de la fermeture, qui etait la cause racine elle-meme.
 *
 * <p>Les cinq scenarios ci-dessus prouvent que la porte TIENT une fois fermee.
 * Aucun ne prouvait qu'elle est fermee AU BON MOMENT, et c'est pourtant la tout
 * le defaut d'origine : le vidage du cache etait deja appele avant C3 M6, mais
 * en dernier et sans rien annuler. Vider un cache n'arrete pas ce qui est en
 * vol, et les ecrans encore montes relancent au rendu suivant.</p>
 *
 * <p>Ce scenario lit donc la SUITE des quatre etapes dans le code, commentaires
 * retires -- les commentaires de `auth.service.ts` decrivent precisement cet
 * ordre, et une explication ne doit pas faire passer sa propre verification.
 * Reordonner ces lignes ramenerait les 401 sans qu'aucun autre test ne bouge.</p>
 */
function withoutComments(relative) {
  return require('fs')
    .readFileSync(path.join(PROJECT_ROOT, relative), 'utf8')
    .replace(/\r\n/g, '\n')
    .replace(/^[ \t]*\/\*[\s\S]*?\*\//gm, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}

scenario("6. la fermeture suit l'ordre qui la rend efficace", (check) => {
  const service = withoutComments('src/features/auth/auth.service.ts');
  const body = service.slice(service.indexOf('async clearLocalSession'));
  const steps = [
    ['la porte est fermee', 'markSessionClosed()'],
    ['ce qui est en vol est annule', 'cancelQueries()'],
    ['les rafraichissements periodiques sont arretes', 'getQueryCache().clear()'],
    ['le cache est vide', 'queryClient.clear()'],
  ];
  const positions = steps.map(([, needle]) => body.indexOf(needle));
  steps.forEach(([label], index) => check(`${label} : presente`, positions[index] >= 0));
  for (let index = 1; index < positions.length; index += 1) {
    check(
      `${steps[index][0]} : apres « ${steps[index - 1][0]} »`,
      positions[index - 1] >= 0 && positions[index] > positions[index - 1],
    );
  }
  /*
   * L'autre chemin de deconnexion : un echec d'authentification terminal. Il
   * efface le jeton lui aussi, donc il doit fermer la porte AVANT de l'effacer.
   */
  const transport = withoutComments('src/services/api/client.ts');
  const terminal = transport.slice(transport.indexOf('async function handleTerminalAuthenticationFailure'));
  const closed = terminal.indexOf('markSessionClosed()');
  const cleared = terminal.indexOf('clearAuthSession()');
  check("l'echec terminal ferme la porte", closed >= 0);
  check("l'echec terminal la ferme avant d'effacer le jeton", closed >= 0 && cleared > closed);
});

/*
 * F6.4 b. Bloquer n'est pas arreter.
 *
 * <p>Le journal du 29/12 montre `REQUEST_BLOCKED_AFTER_LOGOUT` bien pose -- la
 * porte fonctionne -- et pourtant `/posts/me`, `/users/social/stats` et
 * `/interactions/me/likes-received` repartent toutes les 1 a 3 secondes. Les
 * cinq premiers scenarios ne pouvaient pas le voir : ils emettent les requetes
 * eux-memes, donc ils prouvent le refus, jamais l'absence de relance.</p>
 *
 * <p>Deux causes, deux verifications. La requete de compte n'avait aucune
 * condition `enabled`, donc le changement de sa cle -- qui contient
 * l'identifiant du compte, devenu « anonymous » -- en faisait une requete neuve
 * qui partait aussitot. Et l'echec remontait comme une panne ordinaire, donc
 * les deux tentatives par defaut la relancaient.</p>
 */
scenario('7. les requetes de compte sont desactivees sans session', (check) => {
  const source = withoutComments('src/features/profile/useProfile.ts');
  /*
   * Chaque appel de requete est isole, puis on exige qu'il porte une condition.
   * La forme importe peu -- `accountQueries`, `Boolean(userId)` ou une autre --
   * ce qui compte est qu'aucun appel ne parte sans condition du tout.
   */
  const calls = [];
  const pattern = /use(?:Infinite)?Query\(\{/g;
  let found = pattern.exec(source);
  while (found) {
    const start = found.index;
    const end = source.indexOf('\n  });', start);
    calls.push({ at: start, body: source.slice(start, end < 0 ? source.length : end) });
    found = pattern.exec(source);
  }
  check(`toutes les requetes du profil sont vues (${calls.length})`, calls.length >= 9);
  const unguarded = calls.filter(({ body }) => !/\benabled:/.test(body));
  check(
    `aucune requete de compte n'est sans condition (${unguarded.length} en faute)`,
    unguarded.length === 0,
  );
  /* La garde partagee existe, et elle exige une session hydratee. */
  const gate = withoutComments('src/features/auth/account-queries.ts');
  check('la garde lit bien la session', /isAuthenticated/.test(gate) && /isHydrated/.test(gate));
  check('la demonstration reste autorisee', /isDemo \|\|/.test(gate));
});

scenario("8. un refus de session n'est jamais relance", (check) => {
  /*
   * La VRAIE regle du client, pas une copie : elle est lue sur le client lui-meme.
   */
  const { queryClient } = require(path.join(PROJECT_ROOT, 'src/services/query/query-client.ts'));
  const retry = queryClient.getDefaultOptions().queries.retry;
  check('la regle de relance est une fonction', typeof retry === 'function');
  const closed = { code: 'SESSION_CLOSED' };
  check('un refus de session : aucune relance', retry(0, closed) === false);
  check('meme a la premiere tentative', retry(1, closed) === false);
  /* Une panne reseau, elle, garde ses deux tentatives. */
  const network = { code: 'ERR_NETWORK' };
  check('une panne reseau : relancee', retry(0, network) === true);
  check('deux tentatives, pas trois', retry(1, network) === true && retry(2, network) === false);
  /* Une erreur sans code ne doit pas faire tomber la regle. */
  check('une erreur nue ne casse rien', retry(0, new Error('vide')) === true);
  check('une erreur absente non plus', retry(0, null) === true);
});

runAll((check) => {
  check('aucune trace ne porte un jeton en clair',
    !allTraces.some((line) => line.includes('Bearer ')),
    allTraces.filter((line) => line.includes('Bearer ')).join(' | '));
  check('le blocage est tracé, pour qu\'il soit lisible en recette',
    allTraces.some((line) => line.includes('REQUEST_BLOCKED_AFTER_LOGOUT')),
    String(traced('REQUEST_BLOCKED_AFTER_LOGOUT').length));
});
