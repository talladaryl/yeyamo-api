/**
 * 3b.1 i — le bouton rond à roue dentée qui flotte sur tous les écrans.
 *
 * <p><strong>D'où il vient.</strong> Du CLIENT DE DÉVELOPPEMENT D'EXPO, pas de
 * l'application : aucun composant du dépôt ne rend une roue dentée dans un
 * conteneur flottant. C'est l'ouvre-menu du dev client (`expo-dev-client`), que
 * sa documentation décrit comme absent d'un build de production.</p>
 *
 * <p><strong>Ce qu'il ne faut PAS faire, et pourquoi.</strong> J'avais déplacé
 * `expo-dev-client` vers `devDependencies` pour « le retirer des builds autres
 * que le développement ». Daryl l'a annulé, et il a raison : son interface n'est
 * déjà pas embarquée en production, tandis que le déplacer risque d'empêcher la
 * liaison de son module natif et de casser le build `development`. Le paquet
 * reste donc dans `dependencies`.</p>
 *
 * <p><strong>Ce qui reste à faire, et qui ne se teste pas ici.</strong> Vérifier
 * son ABSENCE dans un build `preview` — cela demande un build EAS réel, pas une
 * lecture de fichiers. Ce harnais fixe seulement ce qui est vérifiable hors
 * build : le paquet est à sa place, et l'application ne dessine aucun bouton de
 * ce genre.</p>
 *
 * Execution :  node scripts/tests/_test_dev_client_button.js
 */

'use strict';

const assert = require('assert');
const fs = require('fs');
const path = require('path');
const { createRunner } = require('./_test_bootstrap');

const PROJECT_ROOT = path.join(__dirname, '..', '..');
const read = (relative) => fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8');

const { scenario, runAll } = createRunner('3b.1 i — bouton du client de dev');

scenario('expo-dev-client reste une dépendance de production', () => {
  const manifest = JSON.parse(read('package.json'));
  /*
   * Volontairement dans `dependencies`, et non `devDependencies` : son module
   * natif doit être lié au build `development`, et son interface n'est de toute
   * façon pas incluse en production. Le déplacer casserait la liaison.
   */
  assert.ok(manifest.dependencies['expo-dev-client'],
    'le paquet doit rester dans dependencies — voir l’en-tête de ce fichier');
  assert.ok(!(manifest.devDependencies ?? {})['expo-dev-client'],
    'et ne pas être dupliqué dans devDependencies');
});

scenario('Aucun écran de l’application ne dessine ce bouton', () => {
  /*
   * La preuve que le bouton ne vient pas de nous : aucun composant ne rend une
   * icône de roue dentée dans un conteneur positionné en absolu hors d'un écran
   * de réglages. Si l'un apparaissait, ce harnais le nommerait.
   */
  const offenders = [];
  const walk = (dir) => {
    for (const entry of fs.readdirSync(path.join(PROJECT_ROOT, dir), { withFileTypes: true })) {
      const relative = `${dir}/${entry.name}`;
      if (entry.isDirectory()) { walk(relative); continue; }
      if (!/\.tsx$/.test(entry.name)) continue;
      const source = read(relative);
      const hasGear = /name="(cog|settings|settings-outline|gear)"/.test(source);
      const floats = /position: 'absolute'/.test(source) || /className="[^"]*absolute/.test(source);
      // Un écran de réglages a le droit d'afficher une roue dentée ; un bouton
      // FLOTTANT sur n'importe quel écran, non.
      if (hasGear && floats && !/settings|parametres|paramètres/i.test(relative)) {
        offenders.push(relative);
      }
    }
  };
  ['src/app', 'src/components'].forEach(walk);
  assert.deepEqual(offenders, [], `boutons flottants à roue dentée : ${offenders.join(', ')}`);
});

scenario('La vérification du build preview reste à faire à la main', () => {
  // Elle ne peut pas être automatisée ici : il faut un build EAS réel. Ce
  // scénario existe pour que la tâche ne se perde pas.
  const manifest = JSON.parse(read('eas.json'));
  assert.ok(manifest.build.development.developmentClient === true,
    'le profil development demande bien le dev client');
  assert.ok(!('developmentClient' in manifest.build.preview),
    'le profil preview ne le demande pas — c’est ce qu’il faudra constater à l’écran');
  assert.ok(!('developmentClient' in manifest.build.production),
    'ni le profil production');
});

runAll();
