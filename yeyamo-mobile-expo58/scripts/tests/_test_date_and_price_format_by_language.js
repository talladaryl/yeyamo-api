/**
 * T2 — les dates et les montants suivent la langue, par un seul formateur.
 *
 * <p><strong>Ce que ce test ajoute à `_test_language_format_module.js`.</strong>
 * Celui-là vérifie que `format.ts` calcule juste. Celui-ci vérifie qu'il est
 * RÉELLEMENT BRANCHÉ : qu'un écran traduit n'affiche plus « sam. 2 janv. 2027 »
 * quand la langue est l'anglais, parce que sa locale était écrite en dur.</p>
 *
 * <p>Au début du lot T, 56 points de formatage figeaient `'fr-FR'` -- 12 appels
 * à `Intl.` et 44 à `toLocaleString`. Ce test compte ce qui reste dans le
 * périmètre DÉJÀ converti, et refuse toute régression : un écran traduit ne doit
 * plus en porter un seul.</p>
 *
 * Exécution :  node scripts/tests/_test_date_and_price_format_by_language.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('DateAndPriceFormatByLanguageTest');

const format = require(path.join(PROJECT_ROOT, 'src/features/language/format.ts'));
const STORE = path.join(PROJECT_ROOT, 'src/features/language/language.store.ts');
const { useLanguageStore } = require(STORE);
const { memory } = require('./_test_bootstrap');

function lire(relative) {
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
  const complet = path.join(PROJECT_ROOT, dir);
  if (!fs.existsSync(complet)) return [];
  // Une entree du perimetre peut designer un FICHIER et non un dossier : c'est
  // le cas de (tabs)/explore.tsx, seul fichier traduit de son dossier.
  if (!fs.statSync(complet).isDirectory()) {
    return /\.(ts|tsx)$/.test(dir) ? [dir] : [];
  }
  return fs.readdirSync(complet, { withFileTypes: true }).flatMap((entry) => {
    const relative = `${dir}/${entry.name}`;
    if (entry.isDirectory()) return walk(relative);
    return /\.(ts|tsx)$/.test(entry.name) ? [relative] : [];
  });
}

/**
 * Le périmètre DÉJÀ converti. Il s'étend à chaque phase.
 *
 * <p>Le borner est délibéré : exiger zéro locale figée sur toute l'application
 * dès maintenant rendrait ce test rouge pour du code que T2b et T2c n'ont pas
 * encore touché, et un test rouge en permanence n'apprend plus rien.</p>
 */
const PERIMETRE_CONVERTI = [
  'src/app/(auth)',
  'src/app/(onboarding)',
  'src/components/auth',
  'src/components/language',
  'src/components/onboarding',
  'src/app/(explore)',
  'src/components/explore',
  'src/features/culture/components',
  'src/features/culture/recipe.types.ts',
  'src/app/(tabs)/explore.tsx',
];

/** Une locale écrite en dur : c'est elle qui ignore la langue de l'application. */
const LOCALE_FIGEE = /'fr-FR'|"fr-FR"|'en-US'|"en-US"|'fr'\s*,\s*\{\s*(day|month|year|hour)/;

scenario('Le formateur suit la langue COURANTE, sans qu’on la lui passe', async (check) => {
  memory.clear();
  await useLanguageStore.getState().hydrateLanguage();

  await useLanguageStore.getState().setLanguage('fr', 'settings');
  const frDate = format.formatDate('2027-01-02T09:00:00Z');
  const frMontant = format.formatAmount(7500);

  await useLanguageStore.getState().setLanguage('en', 'settings');
  const enDate = format.formatDate('2027-01-02T09:00:00Z');
  const enMontant = format.formatAmount(7500);

  const plain = (v) => v.replace(/[\s\u00a0\u202f]+/g, ' ');
  check('la date change de langue', plain(frDate) === 'sam. 2 janv. 2027' && plain(enDate) === 'Sat, Jan 2, 2027',
    `${frDate} / ${enDate}`);
  check('le montant change de séparateur',
    plain(frMontant) === '7 500 FCFA' && enMontant === '7,500 FCFA', `${frMontant} / ${enMontant}`);
  check('et FCFA ne change pas', frMontant.endsWith('FCFA') && enMontant.endsWith('FCFA'));
});

scenario('Aucune locale figée dans le périmètre déjà converti', (check) => {
  const fautifs = PERIMETRE_CONVERTI
    .flatMap((dossier) => walk(dossier))
    .filter((relative) => LOCALE_FIGEE.test(strip(lire(relative))));
  check('aucun écran ne fige sa locale', fautifs.length === 0, fautifs.join(', '));
});

scenario('Aucun appel direct à Intl dans le périmètre converti', (check) => {
  /*
   * `Intl` est partiel sous Hermes, et `notation: 'compact'` en est la partie la
   * plus fragile. Les écrans convertis passent par `format.ts`, qui n'en emploie
   * aucun.
   */
  const fautifs = PERIMETRE_CONVERTI
    .flatMap((dossier) => walk(dossier))
    .filter((relative) => /\bIntl\.(DateTimeFormat|NumberFormat)\b/.test(strip(lire(relative))));
  check('aucun Intl', fautifs.length === 0, fautifs.join(', '));
});

scenario('Le reste de l’application est MESURÉ, pas ignoré', (check) => {
  /*
   * Ce qui reste à convertir est compté, pour que le chiffre figure au rapport
   * de chaque phase. Un plafond l'empêche d'augmenter : ajouter une locale figée
   * ailleurs ferait rougir ce scénario.
   */
  const restants = walk('src')
    .filter((relative) => !PERIMETRE_CONVERTI.some((dossier) => relative.startsWith(dossier)))
    .filter((relative) => {
      const source = strip(lire(relative));
      return LOCALE_FIGEE.test(source) || /\bIntl\.(DateTimeFormat|NumberFormat)\b/.test(source);
    });
  /*
   * Le plafond est la MESURE du jour, pas une estimation. Il était de 53 à la
   * fin de T2a ; T2b en a converti sept -- les quatre dates de (explore) et de
   * (tabs)/explore.tsx, la quantité d'ingrédient de `recipe.types.ts`, le
   * libellé de type de `culture.mappers.ts` et la vitesse de lecture du lecteur
   * audio -- et le ramène à 46. T2c et T3 le feront descendre ; il ne doit
   * jamais remonter.
   *
   * <p>Attention à l'unité : ce sont des FICHIERS. Les 56 points cités au
   * rapport T0 étaient des OCCURRENCES (12 `Intl.` et 44 `toLocaleString`), ce
   * qui n'est pas la même chose -- plusieurs occurrences vivent dans un même
   * fichier.</p>
   */
  const PLAFOND = 46;
  check(`il reste ${restants.length} fichier(s) à convertir, plafond ${PLAFOND}`,
    restants.length <= PLAFOND, restants.slice(0, 6).join(', '));
});

scenario('Les deux langues produisent des textes DIFFÉRENTS', (check) => {
  /*
   * Le piège silencieux : un formateur branché mais qui rend la même chose dans
   * les deux langues ne se verrait nulle part.
   */
  const paires = [
    ['date', format.formatDate('2027-01-02T09:00:00Z', 'fr'), format.formatDate('2027-01-02T09:00:00Z', 'en')],
    ['date longue', format.formatDateLong('2027-01-02T09:00:00Z', 'fr'), format.formatDateLong('2027-01-02T09:00:00Z', 'en')],
    ['montant', format.formatAmount(7500, 'fr'), format.formatAmount(7500, 'en')],
    ['compact', format.formatCompact(1234, 'fr'), format.formatCompact(1234, 'en')],
    ['gratuit', format.formatPrice(0, 'fr'), format.formatPrice(0, 'en')],
  ];
  for (const [nom, fr, en] of paires) {
    check(`${nom} — les deux langues diffèrent`, fr !== en, `${fr} / ${en}`);
  }
  // L'heure, elle, est la MÊME : 24 heures dans les deux langues au Cameroun.
  check('l’heure reste identique, et c’est voulu',
    format.formatTime('2027-01-02T09:00:00Z', 'fr') === format.formatTime('2027-01-02T09:00:00Z', 'en'));
});

runAll();
