/**
 * H1.4 — la fiche ouverte depuis une modale ne reste plus derriere elle.
 *
 * <p>Constat de production : un rappel d'evenement ouvrait
 * `(events)/[id]`... INVISIBLE. L'ecran etait charge, mais la modale d'une
 * publication restait affichee par-dessus, et la fermer ramenait au fil : la
 * notification semblait n'avoir rien ouvert.</p>
 *
 * <p>Cause, lue dans le code : la pile native presente une modale PAR-DESSUS la
 * pile. `handleNotificationNavigation` finissait par `router.push(route)` ;
 * empiler un ecran declare `presentation: 'card'` l'ajoute SOUS la modale.
 * Aucune option d'en-tete n'etait en cause -- et la correction n'en touche
 * aucune, pour ne pas reintroduire le remontage d'ecran de T2-A 3.1.</p>
 *
 * <p>Correction : `openDetail` ferme la modale avant d'empiler. Ce harnais
 * tourne contre le VRAI `modal-stack.ts`, avec une doublure d'`expo-router` qui
 * enregistre l'ordre des appels.</p>
 *
 * Execution :  node scripts/tests/_test_modal_navigation.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { createRunner, registerStub } = require('./_test_bootstrap');

/** La doublure du routeur : elle n'enregistre que l'ordre des appels. */
const calls = [];
let dismissable = true;

registerStub('expo-router', {
  __esModule: true,
  router: {
    push: (href) => calls.push(`push:${String(href)}`),
    dismiss: () => calls.push('dismiss'),
    canDismiss: () => dismissable,
  },
});

const modalStack = require(PROJECT_ROOT + '/src/features/navigation/modal-stack.ts');
const { MODAL_ROUTES, isModalRoute, openDetail, rememberCurrentSegments, currentSegments } = modalStack;

const { scenario, runAll } = createRunner();

const read = (relative) =>
  fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');

/** Le code sans ses commentaires : une assertion ne doit pas lire un commentaire. */
const code = (relative) =>
  read(relative)
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n')
    .map((line) => line.replace(/(^|[^:])\/\/.*$/, '$1'))
    .join('\n');

scenario('Une route de modale est reconnue, une fiche ne l\'est pas', (check) => {
  check('la fiche d\'une publication est une modale', isModalRoute(['(post)', '[id]']));
  check('ses commentaires aussi', isModalRoute(['(post)', '[id]', 'comments']));
  check('une story aussi', isModalRoute(['(story)', '[id]']));
  check('la fiche d\'un evenement n\'en est pas une', !isModalRoute(['(events)', '[id]']));
  check('celle d\'un lieu non plus', !isModalRoute(['(places)', '[id]']));
  check('le fil non plus', !isModalRoute(['(tabs)', 'index']));
  check('une route vide non plus', !isModalRoute([]));
  // Un prefixe commun ne suffit pas : la longueur compte.
  check('un sous-chemin plus long n\'est pas confondu',
    !isModalRoute(['(post)', '[id]', 'comments', 'autre']));
});

scenario('Depuis une modale, la modale est fermee AVANT la fiche', (check) => {
  calls.length = 0;
  dismissable = true;
  rememberCurrentSegments(['(post)', '[id]']);
  openDetail('/(events)/42');

  check('deux appels, pas un', calls.length === 2, calls.join(' '));
  check('la modale part en premier', calls[0] === 'dismiss', calls.join(' '));
  check('puis la fiche est empilee', calls[1] === 'push:/(events)/42', calls.join(' '));
});

scenario('Hors modale, rien n\'est ferme', (check) => {
  calls.length = 0;
  dismissable = true;
  rememberCurrentSegments(['(tabs)', 'index']);
  openDetail('/(events)/42');

  check('un seul appel', calls.length === 1, calls.join(' '));
  check('et c\'est l\'empilage', calls[0] === 'push:/(events)/42', calls.join(' '));
});

scenario('Une modale seule dans sa pile n\'est pas fermee de force', (check) => {
  calls.length = 0;
  // `canDismiss()` faux : fermer reviendrait a vider la pile entiere.
  dismissable = false;
  rememberCurrentSegments(['(post)', '[id]']);
  openDetail('/(events)/42');

  check('aucune fermeture', !calls.includes('dismiss'), calls.join(' '));
  check('la fiche est tout de meme ouverte', calls[0] === 'push:/(events)/42', calls.join(' '));
});

scenario('La route affichee est bien celle que la disposition racine publie', (check) => {
  rememberCurrentSegments(['(story)', '[id]']);
  check('elle est relue telle quelle', currentSegments().join('/') === '(story)/[id]');

  const layout = code('src/app/_layout.tsx');
  check('la disposition racine la publie',
    layout.includes('rememberCurrentSegments(segments as readonly string[])'));
  check('elle la publie dans un effet, pas pendant le rendu',
    /useEffect\(\(\) => \{\s*rememberCurrentSegments/.test(layout));
});

scenario('Toute navigation partant d\'une modale passe par openDetail', (check) => {
  const post = code('src/app/(post)/[id].tsx');
  check('la fiche d\'une publication n\'empile plus directement',
    !/router\.push\(/.test(post.replace(/router\.push\(`\/\(post\)\/\$\{id\}\/comments`\)/g, '')),
    'il reste un router.push hors commentaires');
  check('elle ouvre le lieu par openDetail', post.includes('openDetail(`/(places)/'));
  check('et le profil de l\'auteur aussi', post.includes('openDetail(profileHref('));

  const story = code('src/app/(story)/[id].tsx');
  check('la story ouvre la publication partagee par openDetail',
    story.includes('openDetail(`/(post)/${sharedPostId}`'));

  const push = code('src/features/notifications/push.service.ts');
  check('la navigation par notification passe par openDetail',
    push.includes('openDetail(route)'));
  check('et n\'empile plus directement', !push.includes('router.push(route)'));
});

scenario('La liste des modales suit vraiment celle de _layout.tsx', (check) => {
  const layout = read('src/app/_layout.tsx');
  // Chaque `presentation: 'modal' | 'fullScreenModal' | 'transparentModal'`
  // declaree a la racine doit figurer dans MODAL_ROUTES, sinon une fiche
  // ouverte depuis elle disparaitrait a nouveau derriere elle.
  const declared = [];
  const screens = layout.split('<Stack.Screen');
  for (const screen of screens.slice(1)) {
    const block = screen.split('/>')[0];
    if (!/presentation: '(modal|fullScreenModal|transparentModal)'/.test(block)) continue;
    const name = block.match(/name="([^"]+)"/);
    if (name) declared.push(name[1]);
  }
  check('au moins les trois modales connues sont declarees', declared.length >= 3,
    declared.join(' '));
  const known = MODAL_ROUTES.map((segments) => segments.join('/'));
  for (const name of declared) {
    check(`la modale ${name} est connue de MODAL_ROUTES`, known.includes(name),
      known.join(' '));
  }
});

scenario('Aucune option d\'en-tete n\'a ete deplacee (T2-A 3.1)', (check) => {
  const layout = read('src/app/_layout.tsx');
  check('la fiche d\'une sortie garde son en-tete fixe a la racine',
    layout.includes('name="(events)/[id]"')
      && /name="\(events\)\/\[id\]"[\s\S]{0,400}headerTransparent: true/.test(layout));
  const event = code('src/app/(events)/[id].tsx');
  check('et l\'ecran ne redeclare pas ses options',
    !event.includes('<Stack.Screen options'));
});

runAll();
