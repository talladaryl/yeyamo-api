/**
 * NoNavigationHookInListComponentsTest — aucun composant de liste n'interroge la
 * navigation.
 *
 * <p><strong>La cause racine.</strong> expo-router 58 ne dépend plus du tout de
 * React Navigation : son `package.json` ne cite aucun paquet de cette famille,
 * il s'appuie sur `standard-navigation`. La seule copie présente dans
 * `node_modules` vient de `@react-navigation/bottom-tabs`, dépendance directe du
 * projet. Aucun conteneur de navigation n'est donc monté par le routeur, et un
 * crochet de cette famille lit un contexte que RIEN ne fournit : il jette
 * « Couldn't find a navigation object. Is your component inside
 * NavigationContainer? » dès le premier rendu.</p>
 *
 * <p>C'est ce qui faisait tomber Explorer à chaque ouverture : la bande média
 * d'une carte appelait ce crochet, et elle est rendue par dizaines dans les
 * rails de l'écran.</p>
 *
 * <p>Le focus se calcule à l'ÉCRAN, avec le crochet d'expo-router, et descend
 * par une prop ou un contexte. Ce harnais interdit le retour de l'autre forme.</p>
 *
 * Exécution :  node scripts/tests/_test_no_navigation_hook_in_list_components.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

/** Les dossiers où vivent les composants rendus DANS une liste. */
const ROOTS = ['src/components', 'src/features'];

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
/*
 * Les commentaires sont retirés AVANT la recherche : ce harnais et les deux
 * fichiers corrigés citent le paquet fautif pour expliquer ce qui a été retiré,
 * et une explication ne doit pas faire échouer sa propre vérification.
 * L'ancrage en début de ligne distingue un commentaire d'une chaîne.
 */
function strip(source) {
  return source
    .replace(/^[ \t]*\/\*[\s\S]*?\*\//gm, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}

function files() {
  const out = [];
  const walk = (dir) => {
    const absolute = path.join(PROJECT_ROOT, dir);
    if (!fs.existsSync(absolute)) return;
    for (const entry of fs.readdirSync(absolute, { withFileTypes: true })) {
      const relative = `${dir}/${entry.name}`;
      if (entry.isDirectory()) walk(relative);
      else if (entry.name.endsWith('.tsx') || entry.name.endsWith('.ts')) out.push(relative);
    }
  };
  ROOTS.forEach(walk);
  return out;
}

scenario('Aucun import de @react-navigation hors des écrans', (check) => {
  const offenders = files().filter((relative) => /from '@react-navigation/.test(strip(read(relative))));
  check('aucun composant ne dépend de React Navigation', offenders.length === 0,
    offenders.join(', '));
});

scenario('Aucun crochet de navigation dans un composant', (check) => {
  const HOOKS = ['useNavigation', 'useRoute', 'useIsFocused', 'useFocusEffect', 'useNavigationState'];
  const offenders = [];
  for (const relative of files()) {
    const source = strip(read(relative));
    // Seul un import depuis React Navigation est fautif : les crochets homonymes
    // d'expo-router sont, eux, ceux du routeur réellement monté.
    const imports = source.match(/import\s*\{[^}]*\}\s*from\s*'@react-navigation\/[^']*'/g) ?? [];
    for (const line of imports) {
      const found = HOOKS.filter((hook) => line.includes(hook));
      if (found.length) offenders.push(`${relative} → ${found.join(' ')}`);
    }
  }
  check('aucun crochet de navigation importé', offenders.length === 0, offenders.join(' | '));
});

scenario('La bande média lit le focus par le contexte, pas la navigation', (check) => {
  const strip_ = strip(read('src/components/explore/CardMediaStrip.tsx'));
  check('plus aucun appel de crochet de navigation', !/useIsFocused\(\)/.test(strip_));
  check('le focus vient du contexte de l’écran', /fromContext\.isFocused/.test(strip_));

  const area = strip(read('src/features/explore/VisibleArea.tsx'));
  check('le contexte porte le focus', /isFocused: boolean/.test(area));
  check('et l’écran le fournit', /useScrollState\(isFocused = false\)/.test(area));
  // L'état prudent, comme pour la visibilité : hors fournisseur, aucune carte ne
  // lance de minuteur.
  check('hors fournisseur, pas de défilement automatique', /isFocused: false,/.test(area));

  const screen = strip(read('src/app/(tabs)/explore.tsx'));
  check('l’écran calcule le focus une seule fois',
    /import \{ useIsFocused, useRouter \} from 'expo-router'/.test(screen)
    && /const isFocused = useIsFocused\(\);/.test(screen));
  check('et le passe au fournisseur', /useScrollState\(isFocused\)/.test(screen));
});

scenario('La cause racine est vérifiable dans node_modules', (check) => {
  const router = JSON.parse(read('node_modules/expo-router/package.json'));
  const names = Object.keys({ ...router.dependencies, ...router.peerDependencies });
  check('expo-router ne dépend d’aucun paquet @react-navigation',
    names.every((name) => !name.startsWith('@react-navigation')),
    names.filter((name) => name.startsWith('@react-navigation')).join(', '));

  const project = JSON.parse(read('package.json'));
  check('le projet n’en déclare pas non plus directement, sauf les onglets',
    Object.keys(project.dependencies)
      .filter((name) => name.startsWith('@react-navigation'))
      .every((name) => name === '@react-navigation/bottom-tabs'));

  // Le remplacement existe : c'est le crochet du routeur réellement monté.
  const exports = read('node_modules/expo-router/build/exports.d.ts');
  check('expo-router expose bien son propre useIsFocused', /export \{ useIsFocused \}/.test(exports));
  check('et son propre useFocusEffect', /export \{ useFocusEffect/.test(exports));
});

runAll();
