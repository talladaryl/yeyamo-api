/**
 * H2 3.1 — le thème sombre, et la palette qui ne devait plus exister.
 *
 * <p><strong>La cause commune.</strong> Profil > Mes sorties, le menu « ⋯ » d'une
 * story et l'étape du lieu avaient le même défaut : ils exprimaient leurs
 * couleurs avec une SECONDE palette, celle d'avant la refonte — des gris neutres
 * (`#18181B`, `#52525B`, `#A1A1AA`, `#27272A`, `#161616`, `#E4E4E7`, `#F4F4F5`)
 * figés dans des classes NativeWind, souvent par paires `x dark:x`. Le mécanisme
 * marchait — `colorScheme.set()` est bien appelé et `darkMode: 'class'` est bien
 * configuré — mais les VALEURS venaient d'ailleurs : des cartes gris-noir posées
 * sur le bleu nuit `#0B1420` du thème, à côté de cartes `#152231`. D'où des
 * écrans qui « gèrent mal » le thème sombre sans qu'aucun code ne soit en panne.</p>
 *
 * <p>Ce harnais interdit le retour de cette palette et des variantes `dark:`, et
 * plafonne ce qui reste de couleurs littérales pour que le nombre ne puisse que
 * baisser.</p>
 *
 * Execution :  node scripts/tests/_test_theme_tokens.js
 */

'use strict';

require('sucrase/register/ts');
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const { createRunner } = require('./_test_bootstrap');

const PROJECT_ROOT = path.join(__dirname, '..', '..');
const ROOTS = ['src/components', 'src/app'];

/** L'ancienne palette, valeur par valeur. */
const OBSOLETE = ['#18181B', '#52525B', '#A1A1AA', '#27272A', '#161616', '#E4E4E7', '#F4F4F5'];

/**
 * La liste blanche, chaque entrée avec sa raison.
 *
 * <p>Elle ne contient que des surfaces dont le visuel NE SUIT PAS le thème, et
 * c'est délibéré : une visionneuse plein écran est noire dans les deux thèmes,
 * une carte d'accueil a son propre fond, et un composant mort n'est affiché nulle
 * part.</p>
 */
const WHITELIST = [
  ['src/components/feed/FeedShareSheet.tsx', 'feuille posée sur le fil, noir dans les deux thèmes'],
  ['src/components/story/StoryRing.tsx', 'anneau de la visionneuse de story, toujours sombre'],
  ['src/components/feed/VideoCard.tsx', 'composant mort : aucun écran ne le monte'],
  ['src/components/network/OfflineBanner.tsx', 'bandeau système, neutre par construction'],
  ['src/app/(onboarding)/', 'accueil : fond propre, indépendant du thème'],
  // Dette nommée, à reprendre : une table d'état au niveau MODULE, où `colors`
  // n'est pas en portée. La convertir demande d'en faire une fonction du thème.
  //
  // F3.1 : les deux cartes de réservation et de billet en sont sorties. Leur
  // table ne rend plus une couleur mais une TONALITÉ, que le composant traduit
  // en jetons ; les libellés vivent dans un module que le harnais exécute.
  ['src/components/social/ActivityItem.tsx', 'table d’état au niveau module (dette nommée)'],
];

function files() {
  const out = [];
  const walk = (dir) => {
    for (const entry of fs.readdirSync(path.join(PROJECT_ROOT, dir), { withFileTypes: true })) {
      const relative = `${dir}/${entry.name}`;
      if (entry.isDirectory()) walk(relative);
      else if (entry.name.endsWith('.tsx')) out.push(relative);
    }
  };
  ROOTS.forEach(walk);
  return out;
}

const read = (relative) => fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8');
const whitelisted = (relative) =>
  WHITELIST.some(([entry]) => relative.replace(/\\/g, '/').includes(entry.replace(/\\/g, '/')));

const { scenario, runAll } = createRunner('H2 3.1 — jetons du thème');

scenario('Plus aucune variante dark: de NativeWind', () => {
  // Elles dépendent d'une valeur écrite à côté du thème : deux sources pour une
  // seule décision. Le thème est la seule source, et il est lu par `colors`.
  const offenders = files().filter((relative) => /dark:(bg|text|border)-/.test(read(relative)));
  assert.deepEqual(offenders, [], `variantes dark: restantes : ${offenders.join(', ')}`);
});

scenario('L’ancienne palette a disparu des écrans et des composants', () => {
  const offenders = [];
  for (const relative of files()) {
    if (whitelisted(relative)) continue;
    const source = read(relative)
      // Les commentaires citent ces valeurs pour expliquer ce qui a été retiré.
      .replace(/\/\*[\s\S]*?\*\//g, '')
      .split('\n').map((line) => line.replace(/(^|[^:])\/\/.*$/, '$1')).join('\n');
    const found = OBSOLETE.filter((value) => source.toUpperCase().includes(value));
    if (found.length) offenders.push(`${relative} → ${found.join(' ')}`);
  }
  assert.deepEqual(offenders, [], `ancienne palette : ${offenders.join(' | ')}`);
});

scenario('Chaque entrée de la liste blanche porte sa raison', () => {
  for (const [entry, reason] of WHITELIST) {
    assert.ok(reason && reason.length > 12, `${entry} : raison trop courte`);
    // Un chemin qui n'existe plus doit sortir de la liste, pas y dormir.
    assert.ok(fs.existsSync(path.join(PROJECT_ROOT, entry)), `${entry} n’existe plus`);
  }
});

scenario('Les jetons d’état existent dans les DEUX thèmes', () => {
  const theme = read('src/constants/theme.ts');
  for (const token of ['onPrimary', 'success', 'successSoft', 'danger', 'dangerSoft',
    'warning', 'warningSoft']) {
    const count = (theme.match(new RegExp(`\\b${token}:`, 'g')) ?? []).length;
    assert.ok(count >= 2, `${token} doit être défini dans le thème clair ET le sombre (vu ${count})`);
  }
});

scenario('Les trois écrans signalés lisent le thème', () => {
  // Les deux qui portaient la paire `dark:` ; le troisième, la feuille de story,
  // est volontairement sombre et figure dans la liste blanche avec sa raison.
  for (const relative of [
    'src/components/profile/EventParticipantItem.tsx',
    'src/app/(partner)/add-place-step3.tsx',
  ]) {
    const source = read(relative);
    assert.ok(source.includes('useThemeStore'), `${relative} doit lire le thème`);
    assert.ok(/colors = useThemeStore/.test(source), `${relative} doit lier colors`);
  }
});

scenario('Le reste des couleurs littérales ne peut que baisser', () => {
  /*
   * 789 occurrences subsistent, surtout le rouge de marque et du blanc sur ce
   * rouge. Ce ne sont pas elles qui cassaient le thème sombre -- l'ancienne
   * palette le faisait, et elle est partie -- mais le plafond empêche qu'une
   * nouvelle s'ajoute sans décision.
   *
   * MISE A JOUR AP 2.7 c : 801 -> 789. Les six feuilles d'actions ont rendu leur
   * rouge destructeur au jeton `colors.danger`, et la feuille des stories ses
   * quatre couleurs de fond et de texte aux jetons du thème sombre. Le plafond
   * SUIT la baisse : le laisser à 801 aurait rouvert douze places.
   *
   * MISE A JOUR F3.1 : 789 -> 776. Les cartes de réservation et de billet ont
   * rendu leurs treize couleurs d'état aux jetons, dont les deux nouveaux
   * `warning` et `warningSoft` ; leur table ne rend plus une couleur mais une
   * tonalité, traduite dans le composant où `colors` est en portée.
   */
  const CEILING = 776;
  let total = 0;
  for (const relative of files()) {
    total += (read(relative).match(/#[0-9A-Fa-f]{6}\b/g) ?? []).length;
  }
  assert.ok(total <= CEILING,
    `couleurs littérales : ${total} (plafond ${CEILING}). Une couleur ajoutée doit venir du thème.`);
});

runAll();
