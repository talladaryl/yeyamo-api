/**
 * T2-A 3.1 à 3.4 — le clavier qui se ferme, le média qui disparaît.
 *
 * <p>Constat de Daryl, partenaire approuvé : à la création d'une publication, le
 * clavier se ferme, l'image choisie ne s'affiche pas, la publication est
 * impossible. L'explorateur, lui, publie normalement. Et « Créer un lieu »
 * fonctionne depuis le profil mais ferme le clavier depuis l'onglet Créer.</p>
 *
 * <p>Cause racine, lue dans le journal Expo et confirmée dans le code :
 * `(create)/choice.tsx` posait `<Stack.Screen options={{ headerShown: true }} />`
 * alors que `(create)/_layout.tsx` déclarait `headerShown: false` pour la même
 * route. React Navigation voyait la visibilité de l'en-tête CHANGER sur une
 * modale et l'annonçait mot pour mot : « Dynamically changing header's
 * visibility in modals will result in remounting the screen and losing all local
 * state. » `choice` étant le premier écran de la pile, son remontage recrée la
 * pile native entière — tout écran empilé au-dessus perd son état.</p>
 *
 * <p>`(partner)` ne souffrait pas du défaut parce que son layout et ses écrans
 * déclaraient la MÊME valeur : c'est exactement la différence mesurée entre les
 * deux entrées.</p>
 *
 * Exécution :  node scripts/tests/_test_screen_remount.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const APP_ROOT = path.join(PROJECT_ROOT, 'src', 'app');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8');
}
/** Le code seul : les commentaires de ce lot citent le code qu'ils remplacent. */
function code(relative) {
  // Les fins de ligne sont normalisées : ces fichiers mêlent LF et CRLF selon
  // l'outil qui les a écrits, et une recherche multi-lignes s'y casserait.
  return read(relative)
    .replace(/\r\n/g, '\n')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}

/** Tous les fichiers d'écran et de layout, récursivement. */
function appFiles(directory = APP_ROOT, found = []) {
  for (const entry of fs.readdirSync(directory, { withFileTypes: true })) {
    const full = path.join(directory, entry.name);
    if (entry.isDirectory()) appFiles(full, found);
    else if (entry.name.endsWith('.tsx')) found.push(path.relative(PROJECT_ROOT, full).split(path.sep).join('/'));
  }
  return found;
}

const SCREENS = appFiles();

// ---------------------------------------------------------------------------
// Aucune option d'en-tête n'est basculée après le montage
// ---------------------------------------------------------------------------

scenario('Aucun écran ne fait varier la visibilité de son en-tête', (check) => {
  const flipping = SCREENS.filter((file) => {
    const values = new Set((code(file).match(/headerShown:\s*(true|false)/g) ?? []));
    // Un layout a le droit de déclarer les deux : une valeur par défaut pour le
    // groupe, et une autre pour une route précise. Ce qui est interdit, c'est
    // qu'un ÉCRAN en déclare deux, donc qu'il la bascule selon son état.
    return values.size > 1 && !file.endsWith('_layout.tsx');
  });
  check('aucun écran ne déclare deux visibilités différentes',
    flipping.length === 0, flipping.join(', '));
});

scenario('Les écrans de création ne posent plus aucune option d\'en-tête', (check) => {
  check('l\'écran de choix n\'en pose plus',
    !/<Stack\.Screen/.test(code('src/app/(create)/choice.tsx')));
  check('la création de publication non plus',
    !/<Stack\.Screen/.test(code('src/app/(create)/publication.tsx')));
  check('les quatre étapes d\'un lieu partenaire non plus',
    !/<Stack\.Screen/.test(code('src/app/(partner)/add-place-step1.tsx'))
      && !/<Stack\.Screen/.test(code('src/app/(partner)/add-place-step2.tsx'))
      && !/<Stack\.Screen/.test(code('src/app/(partner)/add-place-step3.tsx'))
      && !/<Stack\.Screen/.test(code('src/app/(partner)/add-place-step4.tsx')));
});

scenario('Les options vivent dans les layouts, fixées une fois', (check) => {
  const createLayout = code('src/app/(create)/_layout.tsx');
  check('l\'en-tête vide de l\'écran de choix y est déclaré',
    /headerTitle: '',/.test(createLayout) && /headerLeft: \(\) => null,/.test(createLayout));
  check('le bouton de fermeture de la publication aussi',
    /accessibilityLabel="Fermer"/.test(createLayout));
  check('le titre de la publication est conservé',
    /title: 'Nouvelle publication',/.test(createLayout));
});

// ---------------------------------------------------------------------------
// La présentation est déclarée pour chaque route
// ---------------------------------------------------------------------------

scenario('Chaque route des groupes de création déclare sa présentation', (check) => {
  const createLayout = code('src/app/(create)/_layout.tsx');
  check('le groupe a une présentation par défaut', /presentation: 'card'/.test(createLayout));
  check('l\'écran de choix reste une modale', /presentation: 'modal',/.test(createLayout));
  check('la publication reste une modale',
    /title: 'Nouvelle publication',\n\s*presentation: 'modal',/.test(createLayout));
  check('la story reste en plein écran', /presentation: 'fullScreenModal'/.test(createLayout));
  check('les étapes déclarent la leur', /title, presentation: 'card'/.test(createLayout));

  const partnerLayout = code('src/app/(partner)/_layout.tsx');
  check('les quatre étapes de lieu aussi',
    (partnerLayout.match(/name="add-place-step[1-4]" options=\{\{[^}]*presentation: 'card'/g) ?? []).length === 4);
});

scenario('Les piles dont le premier écran est modal déclarent leur ancre', (check) => {
  const anchor = /export const unstable_settings = \{\s*anchor: 'choice',\s*\};/;
  check('le groupe de création', anchor.test(read('src/app/(create)/_layout.tsx')));
  check('le groupe partenaire', anchor.test(read('src/app/(partner)/_layout.tsx')));
});

scenario('Les routes racine citées par le journal déclarent leur présentation', (check) => {
  const root = code('src/app/_layout.tsx');
  for (const route of ['(events)/[id]', '(events)/[id]/tickets', '(events)/[id]/checkout', '(places)/[id]']) {
    // `(` et `)` sont des métacaractères : sans les échapper, « (events) »
    // devient un groupe de capture et la recherche porte sur « events » seul.
    const escaped = route.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    check(route, new RegExp(`name="${escaped}"[\\s\\S]{0,900}?presentation: 'card'`).test(root));
  }
});

// ---------------------------------------------------------------------------
// Un seul parcours de publication
// ---------------------------------------------------------------------------

scenario('Il n\'y a plus qu\'un composant de création de publication', (check) => {
  const old = code('src/app/(partner)/publication.tsx');
  check('l\'ancien écran redirige', /<Redirect href="\/\(create\)\/publication" \/>/.test(old));
  check('il ne crée plus rien lui-même', !/useCreatePost|useUploadMedia/.test(old));
  check('le menu du profil pointe sur le nouveau',
    /'Nouvelle publication', '\/\(create\)\/publication'/.test(read('src/app/(profile)/menu.tsx')));
  check('le menu partenaire aussi',
    /publication: '\/\(create\)\/publication',/.test(read('src/app/(partner)/choice.tsx')));
});

scenario('Le brouillon de publication est toujours conservé', (check) => {
  const publication = code('src/app/(create)/publication.tsx');
  check('la légende est persistée à chaque frappe', /changeCaption/.test(publication));
  check('l\'association est persistée', /persistAssociation/.test(publication));
  check('le brouillon est relu au montage', /initial\./.test(publication));
});

runAll();
