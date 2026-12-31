/**
 * T2 — plus aucun appel à `i18n.t` dans un composant React.
 *
 * <p><strong>Pourquoi cela compte.</strong> `i18n.t` est une FONCTION : elle rend
 * la bonne phrase dans la langue courante, mais elle ne s'abonne à rien. Un
 * écran déjà monté qui l'emploie ne se re-rend donc PAS au basculement de
 * langue — il garde l'ancienne langue jusqu'à son prochain montage. C'est
 * exactement ce que T1 avait laissé derrière lui, et que T2 vient fermer :
 * `useT()` lit le store Zustand, donc tout composant qui l'appelle suit le
 * changement sur-le-champ.</p>
 *
 * <p><strong>La façade reste, et c'est voulu.</strong> Deux fichiers ne sont pas
 * des composants et lisent l'état au moment de l'appel : `errors.ts`, qui
 * traduit un code d'erreur depuis n'importe où, et `datetime.ts`, qui formate
 * une date. Un crochet y serait impossible — on n'appelle pas un crochet hors
 * d'un composant. Ils sont donc exemptés NOMMÉMENT, pas par une règle large.</p>
 *
 * Exécution :  node scripts/tests/_test_no_legacy_i18n_t_in_components.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('NoLegacyI18nTInComponentsTest');

/**
 * Les SEULS fichiers autorisés à employer la façade, chacun avec sa raison.
 *
 * <p>Toute addition à cette liste doit porter la sienne : c'est ce qui
 * l'empêche de devenir une liste fourre-tout.</p>
 */
const EXEMPTES = new Map([
  ['src/services/api/errors.ts',
    'traduit un code d’erreur depuis n’importe quel appelant, y compris hors composant'],
  ['src/utils/datetime.ts',
    'formate une date depuis des fonctions pures, appelables hors composant'],
  ['src/i18n/i18n.config.ts',
    'c’est la façade elle-même'],
  // T2b.
  ['src/features/artisans/artisans.hooks.ts',
    'lève une Error depuis une fonction de requête, hors du rendu : un crochet y est interdit'],
]);

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
function strip(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}

function walk(dir) {
  return fs.readdirSync(path.join(PROJECT_ROOT, dir), { withFileTypes: true }).flatMap((entry) => {
    const relative = `${dir}/${entry.name}`;
    if (entry.isDirectory()) return walk(relative);
    return /\.(ts|tsx)$/.test(entry.name) ? [relative] : [];
  });
}

scenario('Aucun composant n’appelle encore la façade', (check) => {
  const fautifs = walk('src')
    .filter((relative) => !EXEMPTES.has(relative))
    /*
     * La source NETTOYÉE : ce fichier-ci et plusieurs autres expliquent dans
     * leurs commentaires pourquoi `i18n.t` a été remplacé. Lire la source brute
     * ferait échouer la règle sur la prose qui la justifie.
     */
    .filter((relative) => /\bi18n\.t\(/.test(strip(read(relative))));

  check('plus un seul appel', fautifs.length === 0, fautifs.join(', '));
});

scenario('Les deux fichiers hors composant la gardent, et eux seuls', (check) => {
  for (const [relative, raison] of EXEMPTES) {
    check(`${relative} — ${raison}`, fs.existsSync(path.join(PROJECT_ROOT, relative)), relative);
  }
  /*
   * L'exemption n'est pas un droit acquis : si l'un de ces fichiers cessait
   * d'employer la façade, il devrait sortir de la liste plutôt que d'y dormir.
   */
  const inutiles = [...EXEMPTES.keys()]
    .filter((relative) => relative !== 'src/i18n/i18n.config.ts')
    .filter((relative) => !/\bi18n\.t\(/.test(strip(read(relative))));
  check('aucune exemption devenue inutile', inutiles.length === 0, inutiles.join(', '));
});

scenario('La façade existe toujours, pour eux', (check) => {
  const facade = strip(read('src/i18n/i18n.config.ts'));
  check('elle lit le store', facade.includes('currentLanguage()'));
  check('et elle expose t', /t: translate/.test(facade));
});

scenario('Les écrans convertis emploient bien le crochet', (check) => {
  /*
   * Le symétrique de la première règle : un fichier qui a perdu `i18n.t` doit
   * avoir GAGNÉ `useT`, sans quoi il aurait simplement perdu sa traduction.
   */
  const convertis = [
    'src/app/(explore)/search.tsx',
    'src/app/(profile)/settings.tsx',
    'src/app/(profile)/faq.tsx',
    'src/components/coachmarks/CoachMarks.tsx',
    'src/components/explore/ExploreAdvancedFiltersSheet.tsx',
    'src/components/feed/CommentsSheet.tsx',
    'src/components/onboarding/WelcomeMessage.tsx',
  ];
  for (const relative of convertis) {
    const source = strip(read(relative));
    check(`${relative} — importe useT`,
      source.includes("from '@/features/language/useT'"), relative);
    check(`${relative} — pose le crochet`, /const t = useT\(\);/.test(source), relative);
  }
});

runAll();
