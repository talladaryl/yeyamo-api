/**
 * C1 — amorcage commun des verifications Node (S1 et S2).
 *
 * Charge les vrais modules TypeScript du projet dans Node, par sucrase (deja
 * present dans node_modules : aucune dependance ajoutee). Deux doublures
 * seulement, pour ce que Node ne peut pas fournir :
 *   - `expo-secure-store` : un magasin en memoire. `secure-store.ts` reel tourne
 *     par-dessus, donc les cles et `clearAuthSession()` sont celles de
 *     production.
 *   - `@/config/env` : evite `expo-constants` et fixe une URL de base inerte.
 *
 * Tout le reste -- intercepteurs axios, verrou de rafraichissement, normalisation
 * des erreurs, magasin zustand des centres d'interet -- est le code reel.
 *
 * Fichier ignore par ESLint (motif `_test*`) et hors de tsconfig.json.
 */

'use strict';

const path = require('path');
const Module = require('module');

/** La racine du projet : ce fichier vit dans `scripts/tests/` (C2 F5). */
const PROJECT_ROOT = path.join(__dirname, '..', '..');

globalThis.__DEV__ = true;

// ─── Doublures servies depuis le cache de require ────────────────────────────
const stubPaths = new Map();

function registerStub(id, exports) {
  const filename = path.join(PROJECT_ROOT, `_stub_${id.replace(/[^a-z0-9]+/gi, '_')}.js`);
  const stub = new Module(filename, null);
  stub.filename = filename;
  stub.loaded = true;
  stub.exports = exports;
  require.cache[filename] = stub;
  stubPaths.set(id, filename);
}

/** Le magasin securise, en memoire. */
const memory = new Map();

registerStub('expo-secure-store', {
  __esModule: true,
  async setItemAsync(key, value) { memory.set(key, value); },
  async getItemAsync(key) { return memory.has(key) ? memory.get(key) : null; },
  async deleteItemAsync(key) { memory.delete(key); },
});

registerStub('@/config/env', {
  __esModule: true,
  default: { API_BASE_URL: 'http://127.0.0.1:65000', IS_RELEASE: false },
  isDemoAllowed: () => false,
});

const resolveFilename = Module._resolveFilename;
Module._resolveFilename = function patchedResolve(request, parent, ...rest) {
  if (stubPaths.has(request)) return stubPaths.get(request);
  if (request.startsWith('@/')) {
    return resolveFilename.call(this, path.join(PROJECT_ROOT, 'src', request.slice(2)), parent, ...rest);
  }
  return resolveFilename.call(this, request, parent, ...rest);
};

require('sucrase/register/ts');

const axios = require('axios');
const { AxiosError } = axios;
const client = require(path.join(PROJECT_ROOT, 'src/services/api/client.ts'));
const { secureStore } = require(path.join(PROJECT_ROOT, 'src/services/storage/secure-store.ts'));

// ─── Capture des traces ──────────────────────────────────────────────────────
const traces = [];
/** Toutes les traces de la session, que les scenarios ne vident pas. */
const allTraces = [];
const nativeInfo = console.info.bind(console);
console.info = (...args) => {
  const line = args.map(String).join(' ');
  traces.push(line);
  allTraces.push(line);
};

const traced = (fragment) => traces.filter((line) => line.includes(fragment));

// ─── Reponses de transport ───────────────────────────────────────────────────
function ok(config, data) {
  return {
    data: data ?? { ok: true }, status: 200, statusText: 'OK', headers: {}, config, request: {},
  };
}

function failure(config, status, data) {
  const response = {
    data: data ?? {}, status, statusText: String(status), headers: {}, config, request: {},
  };
  return Promise.reject(new AxiosError(
    `Request failed with status code ${status}`,
    status >= 500 ? 'ERR_BAD_RESPONSE' : 'ERR_BAD_REQUEST',
    config, {}, response,
  ));
}

function networkFailure(config) {
  return Promise.reject(new AxiosError('Network Error', 'ERR_NETWORK', config, {}));
}

/** Un transport asynchrone : les requetes concurrentes doivent pouvoir se croiser. */
const later = (value) => new Promise((resolve) => { setTimeout(() => resolve(value), 10); });

function bearerOf(config) {
  const headers = config.headers;
  const raw = typeof headers?.get === 'function' ? headers.get('Authorization') : headers?.Authorization;
  return typeof raw === 'string' && raw.startsWith('Bearer ') ? raw.slice(7) : null;
}

// ─── Deroulement des scenarios ───────────────────────────────────────────────
function createRunner() {
  const scenarios = [];
  const state = { failures: 0 };

  function check(label, condition, detail) {
    if (condition) return true;
    state.failures += 1;
    nativeInfo(`      FAUX : ${label}${detail ? ` -- ${detail}` : ''}`);
    return false;
  }

  const scenario = (name, run) => scenarios.push({ name, run });

  async function runAll(afterAll) {
    for (const { name, run } of scenarios) {
      const before = state.failures;
      try {
        await run(check);
      } catch (error) {
        state.failures += 1;
        nativeInfo(`      EXCEPTION : ${error && error.message}`);
      }
      nativeInfo(`${state.failures === before ? '  OK  ' : ' ECHEC'}  ${name}`);
    }
    if (afterAll) afterAll(check);
    nativeInfo('');
    nativeInfo(state.failures === 0
      ? `Bilan : ${scenarios.length} scenarios, 0 echec.`
      : `Bilan : ${state.failures} verification(s) en echec.`);
    process.exit(state.failures === 0 ? 0 : 1);
  }

  return { scenario, check, runAll };
}

async function settled(promise) {
  try { return { status: 'fulfilled', value: await promise }; } catch (error) { return { status: 'rejected', error }; }
}

module.exports = {
  registerStub,
  memory,
  axios,
  AxiosError,
  client,
  apiClient: client.apiClient,
  secureStore,
  KEYS: secureStore.KEYS,
  traces,
  allTraces,
  traced,
  nativeInfo,
  ok,
  failure,
  networkFailure,
  later,
  bearerOf,
  createRunner,
  settled,
};
