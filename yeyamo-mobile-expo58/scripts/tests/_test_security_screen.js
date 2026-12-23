/**
 * T2-A 5 — l'écran Sécurité qui plante.
 *
 * <p>Constat du journal Expo : « TypeError: undefined is not a function », pile
 * `map$argument_0` → `SecurityScreen` → `ProfileLayout`, juste après le texte
 * « Une confirmation du mot de passe actuel est requise. » — donc dans la
 * section suivante, celle des sessions.</p>
 *
 * <p>Cause racine : `SessionResponse.id` d'auth-service est un `Long` — la clé
 * de `refresh_tokens`, `BIGINT` depuis V1 — donc le JSON porte `"id": 1234`.
 * L'application le typait `string` et appelait `session.id.slice(0, 8)` :
 * `Number.prototype.slice` n'existe pas. L'écran tombait donc dès qu'une session
 * existait, c'est-à-dire toujours avec un compte serveur. Le mode démo y
 * échappait, parce qu'il court-circuite la section.</p>
 *
 * <p>Ce harnais appelle la VRAIE fonction de libellé avec les deux formes, et
 * vérifie que le contrat de type ne ment plus.</p>
 *
 * Exécution :  node scripts/tests/_test_security_screen.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner, registerStub } = require('./_test_bootstrap');

registerStub('@/services/api/client', {
  __esModule: true,
  apiGet: async () => [],
  apiPost: async () => undefined,
  apiPut: async () => undefined,
  apiDelete: async () => undefined,
  apiClient: { get: async () => ({ data: [] }) },
});

const { sessionLabel } = require(PROJECT_ROOT + '/src/features/auth/auth.api.ts');

const { scenario, runAll } = createRunner();

function read(relative) {
  // Fins de ligne normalisées : ces fichiers mêlent LF et CRLF selon l'outil qui
  // les a écrits, et une recherche multi-lignes s'y casserait.
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
function code(relative) {
  return read(relative)
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}

// ---------------------------------------------------------------------------
// Le libellé, avec ce que le serveur rend VRAIMENT
// ---------------------------------------------------------------------------

scenario('Un identifiant numérique ne fait plus planter l\'écran', (check) => {
  // La forme exacte rendue par auth-service : un Long.
  check('un nombre produit un libellé', sessionLabel(1234) === '1234');
  check('un grand nombre aussi', sessionLabel(9007199254740991) === '9007199254740991');
  check('zéro est un identifiant comme un autre', sessionLabel(0) === '0');
});

scenario('Un identifiant textuel garde son traitement', (check) => {
  check('un UUID est tronqué à huit caractères',
    sessionLabel('21e30b0e-bffc-443a-951d-6ce7bdf680d9') === '21e30b0e');
  check('une chaîne courte est rendue telle quelle', sessionLabel('abc') === 'abc');
  check('exactement huit caractères ne sont pas tronqués', sessionLabel('12345678') === '12345678');
});

scenario('Une donnée inattendue produit un libellé, jamais une exception', (check) => {
  let threw = false;
  try {
    check('null', sessionLabel(null) === '—');
    check('undefined', sessionLabel(undefined) === '—');
    check('une chaîne vide', sessionLabel('   ') === '—');
  } catch {
    threw = true;
  }
  check('aucune exception', threw === false);
});

// ---------------------------------------------------------------------------
// Le contrat, et l'écran
// ---------------------------------------------------------------------------

scenario('Le type dit enfin la vérité sur ce que le serveur envoie', (check) => {
  const api = code('src/features/auth/auth.api.ts');
  check('l\'identifiant accepte les deux formes', /id: string \| number;/.test(api));
  check('la révocation aussi', /revokeSession: \(sessionId: string \| number\)/.test(api));
  check('l\'identifiant est encodé dans l\'URL', /encodeURIComponent\(String\(sessionId\)\)/.test(api));

  const server = fs.readFileSync(path.join(SERVER_ROOT,
    'auth-service/src/main/java/com/yeyamo_mobile/api/auth_service/dto/SessionResponse.java'), 'utf8');
  check('le serveur rend bien un Long', /public record SessionResponse\(\s*Long id,/.test(server));
});

scenario('L\'écran n\'appelle plus .slice sur un identifiant', (check) => {
  const screen = code('src/app/(profile)/security.tsx');
  check('plus aucun .slice sur l\'identifiant', !/session\.id\.slice/.test(screen));
  check('le libellé partagé est utilisé', /sessionLabel\(session\.id\)/.test(screen));
  check('la clé de liste est une chaîne', /key=\{String\(session\.id\)\}/.test(screen));
});

scenario('Une réponse qui n\'est pas un tableau devient un état vide', (check) => {
  const screen = code('src/app/(profile)/security.tsx');
  check('le tableau est vérifié', /Array\.isArray\(sessions\.data\) \? sessions\.data : \[\]/.test(screen));
  check('l\'état vide existe', /Aucune session active retournée par le serveur\./.test(screen));
  check('le chargement et l\'erreur aussi',
    /Chargement des sessions…/.test(screen) && /Impossible de charger les sessions\./.test(screen));
});

scenario('Le même motif n\'existe nulle part ailleurs', (check) => {
  const files = fs.readdirSync(path.join(PROJECT_ROOT, 'src'), { recursive: true })
    .filter((entry) => typeof entry === 'string' && /\.(ts|tsx)$/.test(entry))
    .map((entry) => `src/${String(entry).split(path.sep).join('/')}`)
    .filter((file) => !file.includes('.test.'));
  // Une méthode de chaîne appelée directement sur un identifiant : c'est la
  // forme exacte du défaut, et elle ne survit nulle part.
  const offenders = files.filter((file) =>
    /\.(id|Id)\.(slice|substring|charAt|padStart|startsWith|endsWith)\(/.test(code(file)));
  check('aucun autre identifiant tranché', offenders.length === 0, offenders.join(', '));
});

runAll();
