/**
 * F6.4 - les avertissements de navigation du journal Expo, un par un.
 *
 * <p><strong>Quatre lignes revenaient a chaque demarrage.</strong> Elles sont
 * traitees ici ensemble parce qu'elles partagent une meme nature : une API
 * depreciee ou une declaration qui ne correspond pas au rendu reel. Aucune ne
 * cassait l'application, et c'est precisement le probleme -- elles noyaient le
 * journal ou l'on cherche de vraies erreurs avant une mise en production.</p>
 *
 * <p><strong>1. L'ancre du routeur.</strong> Le reglage historique est annonce
 * deprecie par expo-router lui-meme dans `build/layoutAnchor.js`, ligne 157. Le
 * nouveau nom est `anchor`. Attention : la propriete du meme nom passee a
 * `&lt;Stack&gt;` n'est PAS depreciee, elle ; seule celle du reglage l'est.</p>
 *
 * <p><strong>2. La premiere route d'une pile declaree modale.</strong> C'est la
 * ligne 110 de
 * `expo-router/build/react-navigation/native-stack/views/NativeStackView.native.js`,
 * dont la condition est `index === 0 && isPresentationModal`. Une ancre ne la
 * desactive pas : elle ne fait que designer la route placee en dessous, et
 * designer la modale elle-meme laissait la condition vraie. Le message dit
 * d'ailleurs d'y placer un ecran NON modal. D'ou les deux verifications qui
 * suivent, et non une seule.</p>
 *
 * <p><strong>3. Le selecteur de date.</strong> Sa prop historique est annoncee
 * depreciee par la bibliotheque dans `src/index.d.ts`, ligne 42, au profit de
 * `onValueChange`, `onDismiss` et `onNeutralButtonPress`.</p>
 *
 * <p><strong>4. Le fond d'image de React Native.</strong> Son export est
 * deprecie : le lire declenche l'avertissement depuis
 * `react-native/index.js:70-78`. Nous ne l'employons nulle part, et ce harnais
 * garde cet etat de fait -- l'avertissement qui subsiste au demarrage vient
 * d'une dependance, `react-native-css-interop/dist/runtime/components.js:34`,
 * qui lit cet export au chargement pour lui attacher `className`. Il n'est pas
 * corrigeable depuis `src/`.</p>
 *
 * Execution :  node scripts/tests/_test_no_deprecated_navigation_warnings.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('DeprecatedApisAreGoneTest');

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
/*
 * Les commentaires sont retires AVANT toute recherche. Les layouts corriges
 * CITENT le message d'origine pour expliquer la correction, et une explication
 * ne doit jamais faire echouer sa propre verification.
 */
function strip(source) {
  return source
    .replace(/^[ \t]*\/\*[\s\S]*?\*\//gm, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}
const code = (relative) => strip(read(relative));

/** Tous les fichiers de `src/`, sauf les verifications nommees du depot. */
function sources() {
  const out = [];
  const walk = (dir) => {
    const absolute = path.join(PROJECT_ROOT, dir);
    if (!fs.existsSync(absolute)) return;
    for (const entry of fs.readdirSync(absolute, { withFileTypes: true })) {
      const relative = `${dir}/${entry.name}`;
      if (entry.isDirectory()) walk(relative);
      else if (/\.tsx?$/.test(entry.name) && !/\.test\.mts$/.test(entry.name)) out.push(relative);
    }
  };
  walk('src');
  return out;
}

/** Les layouts de routes, seuls fichiers ou une pile native est declaree. */
const layouts = () => sources().filter((file) => /\/_layout\.tsx$/.test(file));

/*
 * Les presentations que `react-native-screens` traite comme des modales. La
 * liste est volontairement large : c'est la condition `isPresentationModal`
 * d'expo-router qu'elle reproduit, et une presentation oubliee ici ferait
 * passer un defaut.
 */
const MODAL_PRESENTATIONS = [
  'modal',
  'fullScreenModal',
  'formSheet',
  'pageSheet',
  'transparentModal',
  'containedModal',
  'containedTransparentModal',
];
const modalPattern = new RegExp(`presentation:\\s*'(?:${MODAL_PRESENTATIONS.join('|')})'`);

/** L'ancre declaree par un layout, ou `null`. */
function anchorOf(source) {
  const block = source.match(/unstable_settings\s*=\s*\{[\s\S]*?\}/);
  if (!block) return null;
  const found = block[0].match(/anchor:\s*'([^']+)'/);
  return found ? found[1] : null;
}

/** La declaration `<Stack.Screen name="X" … />` d'une route, ou `null`. */
function screenDeclaration(source, name) {
  const start = source.indexOf(`name="${name}"`);
  if (start < 0) return null;
  const end = source.indexOf('/>', start);
  return end < 0 ? source.slice(start) : source.slice(start, end + 2);
}

scenario("le reglage d'ancre deprecie n'est plus employe", (check) => {
  const deprecated = 'initialRoute' + 'Name';
  for (const file of layouts()) {
    const block = code(file).match(/unstable_settings\s*=\s*\{[\s\S]*?\}/);
    check(`${file} : le reglage n'emploie pas le nom deprecie`, !block || !block[0].includes(deprecated));
  }
  /*
   * Le controle inverse : l'ancre EXISTE bien la ou elle a remplace l'ancien
   * nom. Sans lui, supprimer purement le reglage rendrait ce scenario vert.
   */
  check("la pile racine declare une ancre", anchorOf(code('src/app/_layout.tsx')) === 'index');
});

scenario("une route d'ancrage n'est jamais declaree modale", (check) => {
  for (const file of layouts()) {
    const source = code(file);
    const anchor = anchorOf(source);
    if (!anchor) continue;
    const declaration = screenDeclaration(source, anchor);
    check(
      `${file} : l'ancre « ${anchor} » n'est pas une modale`,
      declaration === null || !modalPattern.test(declaration),
    );
  }
});

scenario('un groupe a routes modales declare toujours une ancre', (check) => {
  for (const file of layouts()) {
    const source = code(file);
    if (!modalPattern.test(source)) continue;
    check(`${file} : une ancre est declaree`, anchorOf(source) !== null);
  }
});

/*
 * F6.4. La correction d'un layout ne vaut que si aucun ECRAN ne la defait.
 *
 * <p>`(partner)/choice.tsx` redeclarait `presentation: 'modal'` depuis
 * l'interieur de l'ecran, dans ses DEUX branches de rendu. Les options posees
 * par un ecran l'emportent sur celles du layout : la route redevenait donc la
 * premiere route modale de sa pile native, et l'avertissement ressortait malgre
 * un layout correct. C'est la meme regle que T2-A 3.1 avait deja etablie pour
 * l'en-tete, pour la meme raison -- deux endroits qui declarent la meme chose
 * finissent toujours par diverger.</p>
 */
scenario("aucun ecran ne declare lui-meme sa presentation", (check) => {
  /*
   * Restreint aux fichiers de route, et aux seules declarations
   * `<Stack.Screen>` : ailleurs, « presentation » est un mot ordinaire -- la
   * trace d'ouverture des commentaires porte par exemple un champ de ce nom.
   */
  const guilty = sources()
    .filter((file) => file.startsWith('src/app/') && !/\/_layout\.tsx$/.test(file))
    .filter((file) => {
      const source = code(file);
      const declarations = source.match(/<Stack\.Screen[\s\S]*?\/>/g) ?? [];
      return declarations.some((declaration) => /presentation:\s*'/.test(declaration));
    });
  check(
    `la presentation vient du layout, et de lui seul (${guilty.join(', ') || 'aucun ecran en faute'})`,
    guilty.length === 0,
  );
});

scenario('le selecteur de date emploie les rappels actuels', (check) => {
  const source = code('src/components/ui/DateTimeField.tsx');
  check('le rappel de valeur est branche', source.includes('onValueChange='));
  check('le rappel de fermeture est branche', source.includes('onDismiss='));
  /*
   * La prop depreciee est cherchee UNIQUEMENT sur le selecteur : le champ
   * lui-meme expose un `onChange` a ses appelants, ce qui est son API a lui et
   * n'a rien de deprecie.
   */
  const picker = source.slice(source.indexOf('<DateTimePicker'));
  check('la prop depreciee du selecteur a disparu', !/\bonChange=/.test(picker));
});

scenario("l'export de fond d'image deprecie n'est lu nulle part", (check) => {
  const deprecated = 'Image' + 'Background';
  const guilty = sources().filter((file) => code(file).includes(deprecated));
  check(`aucun fichier de src/ ne le lit (${guilty.join(', ') || 'aucun'})`, guilty.length === 0);
});

runAll();
