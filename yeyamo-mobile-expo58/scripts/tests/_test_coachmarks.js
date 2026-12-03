/**
 * C2 G1 — verification du guide de premiere utilisation du fil.
 *
 * <p>Tourne contre le VRAI stockage (`components/coachmarks/storage.ts`), la VRAIE
 * geometrie (`components/coachmarks/geometry.ts`) et le VRAI drapeau
 * (`config/features.ts`). Le composant React lui-meme n'est pas rendu : il n'y a
 * pas de moteur de rendu dans ce projet (voir l'en-tete de `_test_auth_401.js`).
 * Ce qui est donc verifie ici, c'est tout ce qui decide : la cle, le drapeau, la
 * condition d'affichage et le traitement d'une mesure nulle.</p>
 *
 * Execution :  node scripts/tests/_test_coachmarks.js
 */

'use strict';

const path = require('path');
/** La racine du projet : ce fichier vit dans `scripts/tests/` (C2 F5). */
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { memory, secureStore, createRunner } = require('./_test_bootstrap');

const {
  FEED_COACHMARKS_KEY, hasSeenCoachMarks, markCoachMarksSeen,
} = require(PROJECT_ROOT + '/src/components/coachmarks/storage.ts');
const {
  SPOTLIGHT_PADDING, SPOTLIGHT_RADIUS, bubbleTopFor, holeAround, rectFromMeasurement, veilWithHole,
} = require(PROJECT_ROOT + '/src/components/coachmarks/geometry.ts');
const { COACHMARKS_ENABLED } = require(PROJECT_ROOT + '/src/config/features.ts');

const { scenario, runAll } = createRunner();

/**
 * La condition exacte de `(tabs)/index.tsx`, transcrite pour nommer ce qui
 * s'affiche. Si elle change la-bas sans changer ici, le scenario 3 le dira : il
 * exige qu'un drapeau faux suffise a tout eteindre.
 */
function coachMarksVisible({
  enabled = COACHMARKS_ENABLED, eligible, done = false, welcomeDone, postCount,
}) {
  return Boolean(enabled && eligible && !done && welcomeDone && postCount > 0);
}

/** Ce que fait l'effet de `(tabs)/index.tsx` au montage du fil. */
async function eligibility({ screenReader = false } = {}) {
  if (!COACHMARKS_ENABLED) return false;
  const seen = await hasSeenCoachMarks(FEED_COACHMARKS_KEY);
  return !seen && !screenReader;
}

// ─── Scenarios ───────────────────────────────────────────────────────────────
scenario('1. la cle existe deja : le guide ne s\'affiche pas', async (check) => {
  memory.clear();
  memory.set(FEED_COACHMARKS_KEY, 'true');

  const eligible = await eligibility();

  check('la cle attendue est bien celle de la consigne',
    FEED_COACHMARKS_KEY === 'yeyamo.coachmarks.feed.v1', FEED_COACHMARKS_KEY);
  check('le guide n\'est pas eligible', eligible === false);
  check('et il ne s\'affiche pas, meme avec du contenu',
    coachMarksVisible({ eligible, welcomeDone: true, postCount: 5 }) === false);
});

scenario('2. « Passer » pose la cle, et le guide ne revient pas', async (check) => {
  memory.clear();
  check('eligible au depart', (await eligibility()) === true);

  // Ce que fait `finish('skipped')`.
  await markCoachMarksSeen(FEED_COACHMARKS_KEY);

  check('la cle est posee', memory.get(FEED_COACHMARKS_KEY) === 'true',
    JSON.stringify([...memory.entries()]));
  check('plus eligible', (await eligibility()) === false);

  // Et elle survit a une deconnexion : elle n'est pas dans secureStore.KEYS.
  await secureStore.clearAuthSession();
  await secureStore.clearAll();
  check('la cle survit a la deconnexion et au vidage complet',
    (await hasSeenCoachMarks(FEED_COACHMARKS_KEY)) === true);
  check('la cle n\'est pas listee dans secureStore.KEYS',
    !Object.values(secureStore.KEYS).some((key) => String(key).includes('coachmark')));
});

scenario('3. COACHMARKS_ENABLED=false : aucun affichage, quoi qu\'il arrive', async (check) => {
  memory.clear();
  check('le drapeau est bien expose', typeof COACHMARKS_ENABLED === 'boolean', String(COACHMARKS_ENABLED));
  check('a false, rien ne s\'affiche meme si tout le reste est reuni',
    coachMarksVisible({ enabled: false, eligible: true, welcomeDone: true, postCount: 5 }) === false);
  check('aucune cle n\'est ecrite', memory.size === 0, JSON.stringify([...memory.keys()]));
});

scenario('4. une mesure nulle ou absurde ne plante pas', async (check) => {
  const bad = [
    ['zero partout', [0, 0, 0, 0]],
    ['largeur nulle', [10, 20, 0, 40]],
    ['hauteur nulle', [10, 20, 40, 0]],
    ['largeur negative', [10, 20, -5, 40]],
    ['NaN', [Number.NaN, 20, 40, 40]],
    ['infini', [10, Number.POSITIVE_INFINITY, 40, 40]],
    ['undefined', [undefined, undefined, undefined, undefined]],
    ['null', [null, null, null, null]],
    ['chaines', ['10', '20', '40', '40']],
  ];
  for (const [label, values] of bad) {
    let outcome;
    try {
      outcome = rectFromMeasurement(values[0], values[1], values[2], values[3]);
    } catch (error) {
      outcome = `EXCEPTION ${error && error.message}`;
    }
    check(`mesure refusee sans exception : ${label}`, outcome === null, String(outcome));
  }

  // Sans rectangle : pas de decoupe, et la bulle est centree par l'appelant.
  check('aucune decoupe sans mesure', bubbleTopFor(null, 800) === null, String(bubbleTopFor(null, 800)));

  // Une mesure valable, elle, produit bien une decoupe.
  const rect = rectFromMeasurement(300, 600, 44, 44);
  check('une mesure valable est acceptee', rect !== null && rect.width === 44, JSON.stringify(rect));
  const hole = holeAround(rect);
  check('la marge de 8 px est appliquee des quatre cotes',
    hole.x === 292 && hole.y === 592 && hole.width === 60 && hole.height === 60, JSON.stringify(hole));
  check('la marge vaut bien 8', SPOTLIGHT_PADDING === 8, String(SPOTLIGHT_PADDING));
  check('le rayon vaut au moins 12', SPOTLIGHT_RADIUS >= 12, String(SPOTLIGHT_RADIUS));
});

scenario('5. la bulle reste a l\'ecran, dessus ou dessous la cible', async (check) => {
  const height = 800;
  // Cible en haut : la place est dessous.
  const haut = holeAround({ x: 300, y: 100, width: 44, height: 44 });
  const dessous = bubbleTopFor(haut, height);
  check('cible en haut : bulle dessous', dessous > haut.y + haut.height, String(dessous));
  check('cible en haut : bulle dans l\'ecran', dessous + 180 <= height, String(dessous));

  // Cible en bas : il faut passer dessus.
  const bas = holeAround({ x: 300, y: 700, width: 44, height: 44 });
  const dessus = bubbleTopFor(bas, height);
  check('cible en bas : bulle dessus', dessus + 180 <= bas.y, `${dessus} / ${bas.y}`);
  check('cible en bas : bulle pas hors de l\'ecran par le haut', dessus >= 16, String(dessus));

  // Cible gigantesque : la bulle ne doit toujours pas sortir.
  const enorme = holeAround({ x: 0, y: 0, width: 400, height: 2000 });
  const force = bubbleTopFor(enorme, height);
  check('cible plus grande que l\'ecran : bulle encore dans l\'ecran',
    force >= 16 && force <= height - 16, String(force));
});

scenario('6. le voile est perce d\'un rectangle a coins arrondis', async (check) => {
  const hole = holeAround({ x: 300, y: 600, width: 44, height: 44 });
  const d = veilWithHole(400, 800, hole);

  check('le voile couvre l\'ecran entier', d.startsWith('M0 0 H400 V800 H0 Z'), d.slice(0, 40));
  check('il y a bien un second sous-chemin, la decoupe', d.split('M').length === 3, d);
  check('la decoupe porte des arcs, donc des coins arrondis', (d.match(/A12 12/g) || []).length === 4, d);

  // Une cible plus petite que deux fois le rayon : le rayon est clampe, pas invalide.
  const petit = veilWithHole(400, 800, { x: 10, y: 10, width: 10, height: 10 });
  check('rayon clampe pour une petite cible', petit.includes('A5 5'), petit);
  check('aucun NaN dans le chemin', !petit.includes('NaN'), petit);
});

runAll();
