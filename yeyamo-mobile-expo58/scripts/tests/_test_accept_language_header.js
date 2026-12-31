/**
 * T1, règle 6 — chaque requête porte `Accept-Language`, et il suit la langue.
 *
 * <p><strong>Pourquoi dans le client commun.</strong> Posé écran par écran, un
 * en-tête finit toujours par manquer quelque part. Posé dans l'intercepteur de
 * requête, aucune route ne peut l'oublier — et c'est lui qui décidera la langue
 * du courriel du code d'inscription, AVANT que le compte existe, quand le
 * serveur ne connaît encore aucun profil (T4, point 3).</p>
 *
 * Exécution :  node scripts/tests/_test_accept_language_header.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner, apiClient, client, ok, memory } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('AcceptLanguageHeaderTest');

const STORE = path.join(PROJECT_ROOT, 'src/features/language/language.store.ts');
const { useLanguageStore } = require(STORE);

/** Les en-têtes vus par le transport, dans l'ordre. */
const sent = [];
apiClient.defaults.adapter = (config) => {
  const headers = config.headers || {};
  sent.push({
    url: String(config.url || ''),
    language: headers['Accept-Language'] ?? headers['accept-language'] ?? null,
  });
  return Promise.resolve(ok(config, { ok: true }));
};

function strip(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}

scenario('L’en-tête est posé dans le client commun, pas écran par écran', (check) => {
  const source = strip(fs.readFileSync(path.join(PROJECT_ROOT, 'src/services/api/client.ts'), 'utf8'));
  check('le client pose Accept-Language', /config\.headers\['Accept-Language'\] = currentLanguage\(\)/.test(source));
  /*
   * Aucun écran ne doit le poser lui-même : deux sources pour un même en-tête,
   * c'est la garantie qu'elles divergeront.
   */
  const ailleurs = [];
  const walk = (dir) => fs.readdirSync(dir, { withFileTypes: true }).forEach((entry) => {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) return walk(full);
    if (!/\.(ts|tsx)$/.test(entry.name)) return;
    if (full.endsWith(path.join('services', 'api', 'client.ts'))) return;
    if (/Accept-Language/i.test(fs.readFileSync(full, 'utf8'))) ailleurs.push(full);
  });
  walk(path.join(PROJECT_ROOT, 'src'));
  check('et lui seul', ailleurs.length === 0, ailleurs.join(', '));
});

scenario('Une requête en français porte « fr »', async (check) => {
  memory.clear();
  await useLanguageStore.getState().hydrateLanguage();
  await useLanguageStore.getState().setLanguage('fr', 'settings');
  sent.length = 0;

  await client.apiGet('/countries');

  check('une requête est partie', sent.length === 1, String(sent.length));
  check('elle porte fr', sent[0] && sent[0].language === 'fr', String(sent[0] && sent[0].language));
});

scenario('Un changement de langue est suivi par la requête SUIVANTE', async (check) => {
  await useLanguageStore.getState().setLanguage('en', 'settings');
  sent.length = 0;

  await client.apiGet('/countries');
  await client.apiGet('/categories');

  check('les deux requêtes portent en',
    sent.length === 2 && sent.every((request) => request.language === 'en'),
    sent.map((request) => request.language).join(','));
});

scenario('Les requêtes d’AVANT connexion le portent aussi', async (check) => {
  await useLanguageStore.getState().setLanguage('en', 'auth-screen');
  sent.length = 0;

  // Ces deux routes sont publiques : c'est précisément là que le serveur n'a
  // aucun profil à consulter, et où l'en-tête est la seule source de langue.
  await client.apiPost('/auth/register', { email: 'x@y.z' });
  await client.apiPost('/auth/password/forgot', { email: 'x@y.z' });

  check('l’inscription porte en', sent[0] && sent[0].language === 'en');
  check('le mot de passe oublié porte en', sent[1] && sent[1].language === 'en');
});

scenario('Un en-tête déjà posé par l’appelant est respecté', async (check) => {
  await useLanguageStore.getState().setLanguage('fr', 'settings');
  sent.length = 0;

  await apiClient.get('/countries', { headers: { 'Accept-Language': 'en' } });

  /*
   * L'appelant qui pose l'en-tête lui-même sait mieux : une route qui doit
   * demander une langue précise, quelle que soit celle de l'écran, reste
   * possible.
   */
  check('la valeur de l’appelant l’emporte', sent[0] && sent[0].language === 'en',
    String(sent[0] && sent[0].language));
});

runAll();
