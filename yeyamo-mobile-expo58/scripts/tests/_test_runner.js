/**
 * Lance tous les harnais de `scripts/tests/` (C2 F5).
 *
 * <p>Chacun tourne dans son propre processus : ils reechantillonnent les modules
 * reels du projet, et le magasin en memoire comme le verrou de rafraichissement
 * sont des etats de module. Les partager rendrait l'ordre des fichiers
 * significatif.</p>
 *
 * <p>Decouverte automatique : tout fichier `_test_*.js` de ce dossier est execute,
 * sauf l'amorcage et ce lanceur. Un nouveau harnais n'a donc rien a declarer.</p>
 *
 * Execution :  npm run test:harness
 */

'use strict';

const { spawnSync } = require('child_process');
const fs = require('fs');
const path = require('path');

const EXCLUDED = new Set(['_test_bootstrap.js', '_test_runner.js']);

const files = fs.readdirSync(__dirname)
  .filter((name) => name.startsWith('_test_') && name.endsWith('.js') && !EXCLUDED.has(name))
  .sort();

if (files.length === 0) {
  console.error('Aucun harnais trouve dans scripts/tests/.');
  process.exit(1);
}

let failed = 0;
for (const file of files) {
  console.log(`\n--- ${file} ---`);
  const result = spawnSync(process.execPath, [path.join(__dirname, file)], { stdio: 'inherit' });
  if (result.status !== 0) failed += 1;
}

console.log('');
if (failed === 0) {
  console.log(`${files.length} harnais, 0 echec.`);
  process.exit(0);
}
console.error(`${failed} harnais en echec sur ${files.length}.`);
process.exit(1);
