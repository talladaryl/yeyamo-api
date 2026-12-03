/**
 * C1 S3 — verification de la traduction des erreurs HTTP.
 *
 * Le defaut corrige : `normalizeApiError` lisait `body.title` comme un code
 * metier. Or `spring.mvc.problemdetails.enabled=true` fait renvoyer a tous les
 * services un corps RFC 7807 dont `title` vaut « Bad Request ». Le mobile
 * cherchait donc une traduction pour le code « Bad Request », n'en trouvait
 * pas, affichait « Une erreur est survenue » pour tout 400 et tout 404, et
 * journalisait un avertissement qui envoyait chercher un code metier inexistant.
 *
 * Tourne contre le VRAI `src/services/api/errors.ts` (voir `_test_bootstrap.js`).
 *
 * Execution :  node _test_error_messages.js
 */

'use strict';

const path = require('path');
/** La racine du projet : ce fichier vit dans `scripts/tests/` (C2 F5). */
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const {
  AxiosError, traces, traced, createRunner,
} = require('./_test_bootstrap');

const { normalizeApiError } = require(PROJECT_ROOT + '/src/services/api/errors.ts');
const { i18n } = require(PROJECT_ROOT + '/src/i18n/index.ts');
const fr = require(PROJECT_ROOT + '/src/i18n/locales/fr.json');
const en = require(PROJECT_ROOT + '/src/i18n/locales/en.json');

const { scenario, runAll } = createRunner();

const nativeWarn = console.warn.bind(console);
const warnings = [];
console.warn = (...args) => { warnings.push(args.map(String).join(' ')); };

function httpError(status, body, { url = '/posts/me', method = 'get' } = {}) {
  traces.length = 0;
  warnings.length = 0;
  const config = { url, method };
  const response = {
    data: body, status, statusText: String(status), headers: {}, config, request: {},
  };
  return new AxiosError(
    `Request failed with status code ${status}`,
    status >= 500 ? 'ERR_BAD_RESPONSE' : 'ERR_BAD_REQUEST',
    config, {}, response,
  );
}

/** Le corps exact d'un 400 de Spring avec `problemdetails` actif. */
const problemDetails = (status, title, detail, instance) => ({
  type: 'about:blank', title, status, detail, instance,
});

// ─── Scenarios ───────────────────────────────────────────────────────────────
scenario('1. 400 RFC 7807 : « Bad Request » n\'est plus pris pour un code metier', async (check) => {
  const normalized = normalizeApiError(httpError(400, problemDetails(
    400, 'Bad Request',
    "Required request parameter 'userId' for method parameter type Long is not present",
    '/api/v1/posts/me',
  )));

  check('le code n\'est pas « Bad Request »', normalized.code !== 'Bad Request', String(normalized.code));
  check('le code derive du statut', normalized.code === 'HTTP_400', String(normalized.code));
  check('le message est celui du statut 400', normalized.message === fr.errors.http['400'], normalized.message);
  check('plus d\'avertissement de code sans traduction',
    warnings.filter((line) => line.includes('sans traduction')).length === 0, JSON.stringify(warnings));
  check('le statut, la methode et le chemin sont traces',
    traced('HTTP_ERROR').length === 1 && traced('"status":400').length === 1
    && traced('"path":"/posts/me"').length === 1, JSON.stringify(traced('HTTP_ERROR')));
  check('la phrase anglaise du serveur n\'est pas affichee',
    !normalized.message.includes('Required request parameter'), normalized.message);
  check('elle reste disponible pour le developpement',
    normalized.backendMessage === "Required request parameter 'userId' for method parameter type Long is not present",
    String(normalized.backendMessage));
});

scenario('2. 404 RFC 7807 : message propre au statut', async (check) => {
  const normalized = normalizeApiError(httpError(404, problemDetails(404, 'Not Found', 'No static resource.', '/api/v1/x')));

  check('le code derive du statut', normalized.code === 'HTTP_404', String(normalized.code));
  check('le message est celui du statut 404', normalized.message === fr.errors.http['404'], normalized.message);
  check('le genre reste « client »', normalized.kind === 'client', normalized.kind);
});

scenario('3. la langue de l\'application est respectee', async (check) => {
  await i18n.changeLanguage('en');
  try {
    const normalized = normalizeApiError(httpError(400, problemDetails(400, 'Bad Request', 'x', '/y')));
    check('le message est en anglais', normalized.message === en.errors.http['400'], normalized.message);
    check('les deux langues different', en.errors.http['400'] !== fr.errors.http['400']);
  } finally {
    await i18n.changeLanguage('fr');
  }
  const back = normalizeApiError(httpError(400, problemDetails(400, 'Bad Request', 'x', '/y')));
  check('retour au francais', back.message === fr.errors.http['400'], back.message);
});

scenario('4. un vrai code metier garde la main', async (check) => {
  const normalized = normalizeApiError(httpError(403, { code: 'EVENT_PRIVATE', title: 'Forbidden' }));

  check('le code metier est conserve', normalized.code === 'EVENT_PRIVATE', String(normalized.code));
  check('le message n\'est pas celui du statut', normalized.message !== fr.errors.http['403'], normalized.message);
  check('aucune trace HTTP_ERROR : il y a un code', traced('HTTP_ERROR').length === 0);
});

scenario('5. un code metier inconnu reste signale en developpement', async (check) => {
  const normalized = normalizeApiError(httpError(409, { code: 'UN_CODE_QUI_N_EXISTE_PAS' }));

  check('le code est conserve', normalized.code === 'UN_CODE_QUI_N_EXISTE_PAS', String(normalized.code));
  check('l\'avertissement de traduction manquante est emis',
    warnings.filter((line) => line.includes('UN_CODE_QUI_N_EXISTE_PAS')).length === 1, JSON.stringify(warnings));
});

scenario('6. 503 : le message « service indisponible » est conserve', async (check) => {
  const normalized = normalizeApiError(httpError(503, problemDetails(503, 'Service Unavailable', 'x', '/y')));

  check('le genre est service_unavailable', normalized.kind === 'service_unavailable', normalized.kind);
  check('un message est bien produit', typeof normalized.message === 'string' && normalized.message.length > 10,
    normalized.message);
  check('le message ne parle pas de demande invalide', !normalized.message.includes('invalide'), normalized.message);
});

scenario('7. erreur reseau : aucun code HTTP inventé', async (check) => {
  traces.length = 0;
  const offline = new AxiosError('Network Error', 'ERR_NETWORK', { url: '/posts/me', method: 'get' }, {});
  const normalized = normalizeApiError(offline);

  check('aucun code', normalized.code === undefined, String(normalized.code));
  check('le genre est « network »', normalized.kind === 'network', normalized.kind);
  check('le message parle de connexion', normalized.message.toLowerCase().includes('connexion'), normalized.message);
  check('aucune trace HTTP_ERROR sans statut', traced('HTTP_ERROR').length === 0);
});

scenario('8. un corps technique n\'est jamais remonte', async (check) => {
  const normalized = normalizeApiError(httpError(500, {
    title: 'Internal Server Error',
    detail: 'org.hibernate.exception.ConstraintViolationException: could not execute statement',
  }));

  check('le message technique est ecarte', normalized.backendMessage === undefined, String(normalized.backendMessage));
  check('le message affiche est celui du statut 500', normalized.message === fr.errors.http['500'], normalized.message);
});

runAll((check) => {
  console.warn = nativeWarn;
  const keys = Object.keys(fr.errors.http);
  check('les deux langues couvrent les memes statuts',
    JSON.stringify(keys) === JSON.stringify(Object.keys(en.errors.http)));
  check('toutes les cles sont traduites dans les deux langues',
    keys.every((key) => fr.errors.http[key] && en.errors.http[key] && fr.errors.http[key] !== en.errors.http[key]));
});
