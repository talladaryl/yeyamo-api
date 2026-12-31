/**
 * T2 — les deux dictionnaires sont alignés, et leurs valeurs sont utilisables.
 *
 * <p>Le français est la RÉFÉRENCE. L'anglais doit porter exactement les mêmes
 * clés, les mêmes interpolations et les mêmes formes de pluriel. Une clé qui
 * manque en anglais ne casse rien à l'exécution — `translateIn` se replie sur le
 * français — et c'est précisément le danger : l'écran reste lisible, personne ne
 * le remarque, et l'application parle deux langues à la fois.</p>
 *
 * Exécution :  node scripts/tests/_test_translation_dictionaries_complete.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('TranslationDictionariesCompleteTest');

function lire(nom) {
  return JSON.parse(fs.readFileSync(path.join(PROJECT_ROOT, 'src/i18n/locales', nom), 'utf8'));
}
function aplatir(objet, prefixe = '') {
  const sortie = {};
  for (const [cle, valeur] of Object.entries(objet)) {
    const complete = prefixe ? `${prefixe}.${cle}` : cle;
    if (valeur && typeof valeur === 'object' && !Array.isArray(valeur)) {
      Object.assign(sortie, aplatir(valeur, complete));
    } else {
      sortie[complete] = valeur;
    }
  }
  return sortie;
}

const FR = aplatir(lire('fr.json'));
const EN = aplatir(lire('en.json'));

/** Les interpolations d'un texte : `{{nom}}` et `{nom}`, les deux formes admises. */
function interpolations(texte) {
  const trouvees = new Set();
  for (const m of String(texte).matchAll(/\{\{(\w+)\}\}|\{(\w+)\}/g)) {
    trouvees.add(m[1] ?? m[2]);
  }
  return [...trouvees].sort();
}

/**
 * Les clés dont l'anglais est LÉGITIMEMENT identique au français.
 *
 * <p>Chacune porte sa raison. Sans cette liste, la règle « l'anglais ne doit pas
 * recopier le français » signalerait des mots qui s'écrivent pareil dans les
 * deux langues -- et la relâcher entièrement laisserait passer les vrais oublis
 * de traduction.</p>
 */
const IDENTIQUES_ADMISES = new Map([
  // Le nom d'une langue s'écrit dans sa propre langue, par convention.
  ['settings.languageScreen.frenchTitle', 'le nom de la langue, dans sa propre langue'],
  ['settings.languageScreen.englishTitle', 'idem'],
  // Des mots qui s'écrivent de la même façon dans les deux langues.
  ['auth.email', '« Email » s’écrit pareil'],
  ['chat.conversations', '« Conversations » s’écrit pareil'],
  ['events.date', '« Date » s’écrit pareil'],
  ['events.description', '« Description » s’écrit pareil'],
  ['events.participants', '« Participants » s’écrit pareil'],
  ['places.photos', '« Photos » s’écrit pareil'],
  ['profile.notifications', '« Notifications » s’écrit pareil'],
  ['settings.notifications', 'idem'],
  ['settings.version', '« Version » s’écrit pareil'],
  ['support.version', 'idem'],
  ['support.privacySections.contact.title', '« Contact » s’écrit pareil'],
  ['tabs.chats', '« Messages » s’écrit pareil'],
  ['explore.quickFilters.culture', '« Culture » s’écrit pareil'],
  ['explore.types.culture', 'idem'],
  ['explore.trendTypes.culture', 'idem'],
  ['explore.trendTypes.destination', '« Destination » s’écrit pareil'],
  ['explore.trendTypes.tradition', '« Tradition » s’écrit pareil'],
  ['explore.quickFilters.artisans', '« Artisans » existe tel quel en anglais'],
  ['explore.types.artisan', 'idem'],
  ['explore.trendTypes.artisan', 'idem'],
  ['support.helpSections.artisan.title', 'idem'],
  // Le glossaire : « Story » ne se traduit pas.
  ['create.story', 'le glossaire garde « Story » dans les deux langues'],
  // T2b : le domaine `adventure`.
  ['adventure.budgetLabel', '« Budget » s’écrit pareil'],
  ['adventure.participantsLabel', '« Participants » s’écrit pareil'],
  ['adventure.budgetStandard', '« Standard » s’écrit pareil'],
  ['adventure.budgetPremium', '« Premium » s’écrit pareil'],
  ['adventure.partySolo', '« Solo » s’écrit pareil'],
  ['adventure.budgetRange', 'deux interpolations et un tiret : aucun mot à traduire'],
  ['explore.lists.artsTitle', '« Arts » s’écrit pareil'],
  ['explore.detail.dimensionsLabel', '« Dimensions » s’écrit pareil'],
  ['explore.lessons.questionsLabel', '« Questions » s’écrit pareil'],
  ['explore.recipe.pause', '« Pause » s’écrit pareil'],
  ['explore.lessons.phraseNumber', '« PHRASE » s’écrit pareil, et le reste est une interpolation'],
  ['explore.recipe.totalTime', '« Total » et « min » s’écrivent pareil'],
  // Des noms propres et des valeurs techniques, qui ne se traduisent jamais.
  ['support.aboutTitle', 'le nom du produit'],
  ['support.contactEmail', 'une adresse de courriel'],
  ['support.faq', 'un sigle, identique dans les deux langues'],
  ['explore.advanced.countryPlaceholder', 'un code pays ISO'],
]);

scenario('Les deux dictionnaires portent exactement les mêmes clés', (check) => {
  const manquantesEN = Object.keys(FR).filter((cle) => !(cle in EN));
  const enTropEN = Object.keys(EN).filter((cle) => !(cle in FR));
  check('aucune clé absente de l’anglais', manquantesEN.length === 0,
    manquantesEN.slice(0, 8).join(', '));
  check('aucune clé en trop dans l’anglais', enTropEN.length === 0,
    enTropEN.slice(0, 8).join(', '));
  check('et le compte est le même', Object.keys(FR).length === Object.keys(EN).length,
    `fr=${Object.keys(FR).length} en=${Object.keys(EN).length}`);
});

scenario('Aucune valeur vide, dans aucune des deux langues', (check) => {
  for (const [langue, table] of [['fr', FR], ['en', EN]]) {
    const vides = Object.entries(table)
      .filter(([, valeur]) => typeof valeur !== 'string' || valeur.trim() === '')
      .map(([cle]) => cle);
    check(`${langue} — aucune valeur vide`, vides.length === 0, vides.slice(0, 8).join(', '));
  }
});

scenario('Les interpolations sont identiques dans les deux langues', (check) => {
  const divergentes = Object.keys(FR)
    .filter((cle) => cle in EN)
    .filter((cle) => interpolations(FR[cle]).join(',') !== interpolations(EN[cle]).join(','));
  /*
   * Une interpolation perdue en anglais affiche « {{count}} » tel quel à
   * l'écran, ou pire, fait disparaître le nombre.
   */
  check('aucune divergence', divergentes.length === 0,
    divergentes.slice(0, 6).map((cle) =>
      `${cle} [fr: ${interpolations(FR[cle])}] [en: ${interpolations(EN[cle])}]`).join(' | '));
});

scenario('Les pluriels portent les mêmes formes des deux côtés', (check) => {
  /*
   * Une clé de pluriel se reconnaît à ses enfants `one` et `other`. Si le
   * français en a deux et l'anglais une, le pluriel anglais se replie
   * silencieusement sur le français.
   */
  const racines = new Set(
    Object.keys(FR).filter((cle) => /\.(one|other)$/.test(cle))
      .map((cle) => cle.replace(/\.(one|other)$/, '')));
  const boiteuses = [];
  for (const racine of racines) {
    for (const forme of ['one', 'other']) {
      const cle = `${racine}.${forme}`;
      if ((cle in FR) !== (cle in EN)) boiteuses.push(cle);
    }
  }
  check('chaque pluriel a ses deux formes dans les deux langues',
    boiteuses.length === 0, boiteuses.join(', '));
  check('et il existe bien des pluriels à vérifier', racines.size > 0, String(racines.size));
});

scenario('L’anglais ne recopie pas le français, sauf raison écrite', (check) => {
  const identiques = Object.keys(FR)
    .filter((cle) => cle in EN && FR[cle] === EN[cle])
    .filter((cle) => !IDENTIQUES_ADMISES.has(cle));
  check('aucune valeur recopiée sans raison', identiques.length === 0,
    identiques.slice(0, 10).join(', '));
  /*
   * L'exemption n'est pas un droit acquis : une clé qui aurait été traduite
   * depuis doit sortir de la liste plutôt que d'y dormir.
   */
  const inutiles = [...IDENTIQUES_ADMISES.keys()]
    .filter((cle) => cle in FR && cle in EN && FR[cle] !== EN[cle]);
  check('aucune exemption devenue inutile', inutiles.length === 0, inutiles.join(', '));
});

scenario('Les clés sont nommées par DOMAINE, jamais par leur texte', (check) => {
  const racines = new Set(Object.keys(FR).map((cle) => cle.split('.')[0]));
  check('chaque clé vit dans un domaine', [...racines].every((racine) => /^[a-z][a-zA-Z]*$/.test(racine)),
    [...racines].filter((racine) => !/^[a-z][a-zA-Z]*$/.test(racine)).join(', '));
  // Une clé plate à la racine n'appartient à aucun domaine.
  const plates = Object.keys(FR).filter((cle) => !cle.includes('.'));
  check('aucune clé à la racine', plates.length === 0, plates.join(', '));
});

runAll();
