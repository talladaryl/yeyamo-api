/**
 * H2 3.3 et 3.4 — le menu du profil et les routes des paramètres.
 *
 * <p><strong>3.3.</strong> Paramètres > « Centres d'intérêt » ouvrait le FIL. La
 * route était bonne et l'écran lisait bien `mode=edit` : c'est le garde de
 * navigation du layout racine qui renvoyait vers `/(tabs)` tout compte ayant
 * déjà choisi ses centres d'intérêt, `interests` compris. La décision était
 * prise au-dessus de l'écran, donc rien en lui ne pouvait l'empêcher.</p>
 *
 * <p><strong>3.4.</strong> Le menu d'un partenaire REMPLAÇAIT celui de
 * l'explorateur au lieu de s'y ajouter : un compte professionnel perdait ses
 * publications, ses favoris, ses billets, ses réservations — et « Paramètres »,
 * d'où viennent le thème, la langue, les notifications, la confidentialité, la
 * sécurité et l'aide.</p>
 *
 * Execution :  node scripts/tests/_test_profile_menu_routes.js
 */

'use strict';

require('sucrase/register/ts');
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const { createRunner } = require('./_test_bootstrap');

const PROJECT_ROOT = path.join(__dirname, '..', '..');
const read = (relative) => fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
const exists = (relative) => fs.existsSync(path.join(PROJECT_ROOT, relative));

const { scenario, runAll } = createRunner('H2 3.3 / 3.4 — menu et routes');

// ---- 3.3 : chaque entrée des Paramètres mène où elle l'annonce ------------

scenario('Chaque route des Paramètres existe vraiment', () => {
  const settings = read('src/app/(profile)/settings.tsx');
  const routes = [...settings.matchAll(/router\.push\('(\/[^']+)'\)/g)].map((m) => m[1]);
  assert.ok(routes.length >= 11, `routes trouvées : ${routes.length}`);

  const missing = [];
  for (const route of routes) {
    // `/(profile)/x` → src/app/(profile)/x.tsx ; `/x?query` → src/app/x.tsx
    const file = `src/app${route.split('?')[0]}.tsx`;
    if (!exists(file)) missing.push(`${route} → ${file}`);
  }
  assert.deepEqual(missing, [], `routes sans écran : ${missing.join(', ')}`);
});

scenario('Les centres d’intérêt ouverts depuis les Paramètres ne sont plus expulsés', () => {
  const settings = read('src/app/(profile)/settings.tsx');
  assert.ok(settings.includes("router.push('/interests?mode=edit')"),
    'le menu doit demander le mode édition');

  const layout = read('src/app/_layout.tsx');
  // Le garde distingue désormais la visite délibérée de l'atterrissage.
  assert.ok(layout.includes("const inInterestsEditing = inInterests && searchParams.mode === 'edit';"));
  assert.ok(layout.includes('(inInterests && !inInterestsEditing)'),
    'l’expulsion ne doit plus s’appliquer à une visite délibérée');
  // Et il se rejoue quand le mode change.
  assert.ok(/searchParams\.mode,/.test(layout), 'le mode doit figurer dans les dépendances');
});

scenario('La raison d’être du garde reste entière', () => {
  const layout = read('src/app/_layout.tsx');
  // Un compte qui n'a PAS encore choisi est toujours ramené à l'écran de choix :
  // c'est l'autre branche, et elle ne doit pas avoir bougé.
  assert.ok(layout.includes("router.replace('/interests');"));
  assert.ok(layout.includes('&& !hasCompletedInterestSelection'));
});

// ---- 3.4 : le partenaire a tout l'explorateur, plus ses outils ------------

scenario('Un partenaire garde TOUTES les entrées de l’explorateur', () => {
  const menu = read('src/app/(profile)/menu.tsx');
  assert.ok(
    menu.includes('[...buildPartnerSections(features), explorerPlannerSection, ...explorerSections]'),
    'les sections du partenaire s’ajoutent, elles ne remplacent plus',
  );
  // Ses outils d'abord, l'explorateur ensuite : l'ordre est la décision.
  const partnerIndex = menu.indexOf('buildPartnerSections(features), explorerPlannerSection');
  assert.ok(partnerIndex > 0);
});

scenario('« Paramètres » est atteignable par les deux rôles', () => {
  const menu = read('src/app/(profile)/menu.tsx');
  // L'entrée vit dans « Accès rapide », section de l'explorateur : c'est
  // précisément elle que le partenaire perdait.
  assert.ok(menu.includes("'Paramètres', '/(profile)/settings'"));
  const quickAccess = menu.slice(menu.indexOf("['Accès rapide'"));
  assert.ok(quickAccess.slice(0, quickAccess.indexOf(']],')).includes("'/(profile)/settings'"));
});

scenario('La déconnexion n’a jamais dépendu du rôle', () => {
  const menu = read('src/app/(profile)/menu.tsx');
  // Elle est rendue hors des sections : les deux rôles l'ont toujours eue.
  assert.ok(menu.includes('onPress={confirmLogout}'));
  const sections = menu.slice(menu.indexOf('const explorerSections'), menu.indexOf('const confirmLogout'));
  assert.ok(!sections.includes('confirmLogout'), 'la déconnexion n’est pas une entrée de section');
});

runAll();
