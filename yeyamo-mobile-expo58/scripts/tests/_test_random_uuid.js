/**
 * C5b — un identifiant aleatoire qui tient sous Hermes.
 *
 * <p>Defaut constate (Expo Go iOS, Hermes) : a l'ouverture de l'etape du lieu,
 * « ReferenceError: Property 'crypto' doesn't exist », leve par
 * `uuid/dist/v4.js` qui appelle `crypto.randomUUID` sans garde. Hermes n'expose
 * pas l'objet global `crypto`, ni dans Expo Go ni dans un build. Les harnais ne
 * pouvaient pas le voir : Node, lui, a `crypto`.</p>
 *
 * <p>Ce harnais SUPPRIME `globalThis.crypto` avant de charger le module, pour
 * se mettre dans l'etat reel du telephone. Il tourne contre le VRAI
 * `src/utils/id.ts`.</p>
 *
 * Execution :  node scripts/tests/_test_random_uuid.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner, nativeInfo } = require('./_test_bootstrap');

// ─── L'etat de Hermes : aucun objet global `crypto` ─────────────────────────
delete globalThis.crypto;

const ID_MODULE = PROJECT_ROOT + '/src/utils/id.ts';
const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

// `expo-crypto` est un module natif : sous Node il est double. `nativeUuid`
// decide ce que le natif rend, ou s'il echoue.
let nativeUuid = null;
let nativeThrows = false;
let nativeCalls = 0;
registerStub('expo-crypto', {
  __esModule: true,
  randomUUID() {
    nativeCalls += 1;
    if (nativeThrows) throw new Error('ExpoCrypto native module is not available');
    return nativeUuid;
  },
});

/** Recharge le module pour repartir d'un etat vierge. */
function freshModule() {
  delete require.cache[require.resolve(ID_MODULE)];
  return require(ID_MODULE);
}

const { scenario, runAll } = createRunner();

scenario('Sans `crypto` global et sans module natif : un UUID v4 valide', (check) => {
  nativeThrows = true;
  nativeCalls = 0;
  check('l\'etat du test est bien celui de Hermes', typeof globalThis.crypto === 'undefined',
    String(typeof globalThis.crypto));

  const { randomUuid } = freshModule();

  let thrown = null;
  let value = null;
  try { value = randomUuid(); } catch (error) { thrown = error; }

  check('aucune exception', thrown === null, String(thrown && thrown.message));
  check('le format est un UUID v4', UUID_V4.test(String(value)), String(value));
  check('36 caracteres', String(value).length === 36, String(String(value).length));
  check('le chiffre de version est 4', String(value)[14] === '4', String(value)[14]);
  check('la variante est 8, 9, a ou b', '89ab'.includes(String(value)[19]), String(value)[19]);
  check('aucune majuscule', String(value) === String(value).toLowerCase(), String(value));
  check('le natif a bien ete tente', nativeCalls === 1, String(nativeCalls));
});

scenario('Deux appels rendent deux valeurs differentes', (check) => {
  nativeThrows = true;
  const { randomUuid } = freshModule();

  const values = new Set();
  let thrown = null;
  try {
    for (let i = 0; i < 500; i += 1) values.add(randomUuid());
  } catch (error) { thrown = error; }

  check('aucune exception sur 500 appels', thrown === null, String(thrown && thrown.message));
  check('deux appels diffèrent', values.size === 500, `${values.size} valeurs distinctes sur 500`);
  check('toutes valides', [...values].every((value) => UUID_V4.test(value)));
});

scenario('Quand le module natif repond, c\'est SA valeur qui est rendue', (check) => {
  nativeThrows = false;
  nativeUuid = '0f8fad5b-d9cb-469f-a165-70867728950e';
  nativeCalls = 0;
  const { randomUuid } = freshModule();

  const value = randomUuid();

  check('la valeur native est rendue', value === nativeUuid, value);
  check('un seul appel natif', nativeCalls === 1, String(nativeCalls));
});

scenario('Une reponse native mal formee est refusee, pas propagee', (check) => {
  nativeThrows = false;
  nativeUuid = 'PAS-UN-UUID';
  const { randomUuid } = freshModule();

  const value = randomUuid();

  check('le repli prend la main', UUID_V4.test(value), value);
  check('la valeur douteuse n\'est pas rendue', value !== 'PAS-UN-UUID');
});

scenario('Le module ne touche jamais a `globalThis.crypto`', (check) => {
  nativeThrows = true;
  // Les commentaires citent le defaut (« crypto.randomUUID ») : seul le CODE
  // compte ici, sinon le test interdirait d'expliquer la panne corrigee.
  const source = require('fs').readFileSync(path.join(PROJECT_ROOT, 'src/utils/id.ts'), 'utf8');
  const code = source.split('\n')
    .filter((line) => !/^\s*(\/\/|\*|\/\*)/.test(line))
    .join('\n');
  check('aucune reference a crypto global dans le code',
    !/globalThis\.crypto|window\.crypto|[^.\w]crypto\./.test(code),
    'une reference a l\'objet global subsiste');

  const { randomUuid, isUuidV4 } = freshModule();
  randomUuid();
  check('toujours aucun `crypto` global', typeof globalThis.crypto === 'undefined');
  check('le validateur exporte reconnait sa propre sortie', isUuidV4(randomUuid()));
  check('et refuse autre chose', !isUuidV4('mobile-1733827200000-ab12cd34ef'));
});

scenario('Plus aucun import de `uuid` dans src/', (check) => {
  const { execFileSync } = require('child_process');
  let output = '';
  try {
    output = execFileSync('git', ['grep', '-n', '-e', "from 'uuid'", '-e', "require('uuid')", '--',
      'yeyamo-mobile-expo58/src'], { cwd: path.join(PROJECT_ROOT, '..'), encoding: 'utf8' });
  } catch (error) {
    // `git grep` sort en 1 quand il ne trouve rien : c'est le resultat attendu.
    output = (error.stdout || '').toString();
  }
  check('aucune occurrence', output.trim() === '', output.trim());
});

runAll(() => { nativeInfo(''); });
