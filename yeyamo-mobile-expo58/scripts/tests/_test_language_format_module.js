/**
 * T1 — le formateur sans `Intl`, et la détection de la langue du téléphone.
 *
 * <p><strong>Pourquoi sans `Intl`.</strong> Le moteur est Hermes — `jsEngine`
 * n'est épinglé ni dans `app.json` ni dans `app.config.ts`, donc c'est le défaut
 * d'Expo SDK 58 — et aucun polyfill n'est installé. Son `Intl` est partiel, et
 * `notation: 'compact'`, employé cinq fois dans l'application, en est la partie
 * la plus fragile. Deux langues et un fuseau tiennent dans des tables, et une
 * table se vérifie ici, sous Node, ce qu'un comportement dépendant du moteur ne
 * permet pas.</p>
 *
 * <p>Africa/Douala est à UTC+1 toute l'année : le Cameroun n'observe pas l'heure
 * d'été, donc un décalage fixe est EXACT, pas approché.</p>
 *
 * Exécution :  node scripts/tests/_test_language_format_module.js
 */

'use strict';

const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner, memory } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('DeviceLocaleDetectionTest');

const FORMAT = path.join(PROJECT_ROOT, 'src/features/language/format.ts');
const MAPPING = path.join(PROJECT_ROOT, 'src/features/language/language.mapping.ts');
const STORE = path.join(PROJECT_ROOT, 'src/features/language/language.store.ts');

const format = require(FORMAT);
const { fromDeviceLocale } = require(MAPPING);

/** Les espaces insécables se comparent mal à l'œil : on les normalise. */
const plain = (value) => value.replace(/[\s\u00a0\u202f]+/g, ' ');

/** Le samedi 2 janvier 2027, 10:00 à Douala, soit 09:00 UTC. */
const SAMEDI = '2027-01-02T09:00:00Z';

scenario('La date et l’heure, dans les deux langues', (check) => {
  check('fr : sam. 2 janv. 2027',
    plain(format.formatDate(SAMEDI, 'fr')) === 'sam. 2 janv. 2027', format.formatDate(SAMEDI, 'fr'));
  check('en : Sat, Jan 2, 2027',
    plain(format.formatDate(SAMEDI, 'en')) === 'Sat, Jan 2, 2027', format.formatDate(SAMEDI, 'en'));
  check('fr : sam. 2 janv. 2027 à 10:00',
    plain(format.formatDateTime(SAMEDI, 'fr')) === 'sam. 2 janv. 2027 à 10:00',
    format.formatDateTime(SAMEDI, 'fr'));
  check('en : Sat, Jan 2, 2027 at 10:00',
    plain(format.formatDateTime(SAMEDI, 'en')) === 'Sat, Jan 2, 2027 at 10:00',
    format.formatDateTime(SAMEDI, 'en'));
  check('l’heure est sur 24 heures dans les deux langues',
    format.formatTime(SAMEDI, 'fr') === '10:00' && format.formatTime(SAMEDI, 'en') === '10:00');
  check('la date longue suit la langue',
    plain(format.formatDateLong(SAMEDI, 'fr')) === '2 janvier 2027'
      && plain(format.formatDateLong(SAMEDI, 'en')) === 'January 2, 2027');
});

scenario('Le fuseau est celui de Douala, pas celui de l’appareil', (check) => {
  /*
   * 23:30 UTC le 1er janvier, c'est déjà le 2 janvier à Douala. C'est
   * exactement le décalage de journée qui faussait les bornes de période en G4.
   */
  const minuitMoins30 = '2027-01-01T23:30:00Z';
  check('23:30 UTC tombe le 2 janvier à Douala',
    plain(format.formatDate(minuitMoins30, 'fr')) === 'sam. 2 janv. 2027',
    format.formatDate(minuitMoins30, 'fr'));
  check('et il est 00:30', format.formatTime(minuitMoins30) === '00:30');
});

scenario('Les montants : FCFA ne se traduit pas, le séparateur si', (check) => {
  check('fr : 7 500 FCFA', plain(format.formatAmount(7500, 'fr')) === '7 500 FCFA',
    format.formatAmount(7500, 'fr'));
  check('en : 7,500 FCFA', format.formatAmount(7500, 'en') === '7,500 FCFA',
    format.formatAmount(7500, 'en'));
  check('un million se groupe deux fois',
    plain(format.formatAmount(1234567, 'fr')) === '1 234 567 FCFA'
      && format.formatAmount(1234567, 'en') === '1,234,567 FCFA');
  check('zéro devient Gratuit ou Free',
    format.formatPrice(0, 'fr') === 'Gratuit' && format.formatPrice(0, 'en') === 'Free');
  check('une valeur absente donne un tiret, jamais zéro',
    format.formatAmount(null) === '—' && format.formatAmount(undefined) === '—');
});

scenario('La forme compacte remplace notation: compact', (check) => {
  check('fr : 1,2 k', plain(format.formatCompact(1234, 'fr')) === '1,2 k', format.formatCompact(1234, 'fr'));
  check('en : 1.2k', format.formatCompact(1234, 'en') === '1.2k', format.formatCompact(1234, 'en'));
  check('fr : 3,4 M', plain(format.formatCompact(3_400_000, 'fr')) === '3,4 M',
    format.formatCompact(3_400_000, 'fr'));
  check('en : 3.4M', format.formatCompact(3_400_000, 'en') === '3.4M', format.formatCompact(3_400_000, 'en'));
  // Une décimale nulle n'apporte rien : « 2 k », pas « 2,0 k ».
  check('2000 ne porte pas de décimale inutile',
    plain(format.formatCompact(2000, 'fr')) === '2 k' && format.formatCompact(2000, 'en') === '2k',
    format.formatCompact(2000, 'fr'));
  // En dessous de mille, « 0,9 k » serait moins lisible que « 900 ».
  check('900 reste 900', format.formatCompact(900, 'fr') === '900' && format.formatCompact(900, 'en') === '900');
});

scenario('Aucun appel à Intl ni à toLocaleString dans le module', (check) => {
  const fs = require('fs');
  const source = fs.readFileSync(FORMAT, 'utf8')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n').filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*')).join('\n');
  check('aucun Intl', !/\bIntl\b/.test(source));
  check('aucun toLocaleString', !/toLocaleString/.test(source));
});

scenario('La langue du téléphone suit la règle des deux premières lettres', (check) => {
  check('en-GB donne en', fromDeviceLocale('en-GB') === 'en');
  check('en-US donne en', fromDeviceLocale('en-US') === 'en');
  check('fr-CM donne fr', fromDeviceLocale('fr-CM') === 'fr');
  check('de-DE donne fr', fromDeviceLocale('de-DE') === 'fr');
  check('une valeur vide donne fr', fromDeviceLocale('') === 'fr');
  check('nul et indéfini donnent fr',
    fromDeviceLocale(null) === 'fr' && fromDeviceLocale(undefined) === 'fr');
  check('la casse ne change rien', fromDeviceLocale('EN') === 'en');
});

scenario('Un moteur sans Intl ne fait pas tomber la détection', async (check) => {
  memory.clear();
  delete require.cache[require.resolve(STORE)];
  const original = global.Intl;
  // Le cas que la nouvelle architecture de React Native rend possible.
  global.Intl = { DateTimeFormat: () => { throw new Error('Intl absent'); } };
  try {
    const { deviceLocale, useLanguageStore } = require(STORE);
    check('la locale est nulle plutôt qu’une exception', deviceLocale() === null);
    await useLanguageStore.getState().hydrateLanguage();
    check('et l’application démarre en français',
      useLanguageStore.getState().language === 'fr');
  } finally {
    global.Intl = original;
    delete require.cache[require.resolve(STORE)];
  }
});

scenario('Dates limites à Douala', (check) => {
  for (const language of ['fr', 'en']) {
    for (const invalid of [null, undefined, 'invalid', NaN]) {
      check('date absente ou invalide', format.formatDateTime(invalid, language) === '');
    }
    check('passé', format.formatDateTime('2000-01-01T09:00:00Z', language).includes('2000'));
    check('futur, changement d’année', format.formatDateTime('2030-12-31T23:00:00Z', language).includes('2031'));
  }
});

runAll();
