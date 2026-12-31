/**
 * T2 — le glossaire est respecté dans les deux dictionnaires.
 *
 * <p>Un glossaire que rien ne vérifie n'est qu'une intention. Celui-ci vit dans
 * `src/i18n/GLOSSARY.md`, et ce test le CONFRONTE aux traductions : si une clé
 * française emploie « Établissement », son anglais doit dire « venue », pas
 * « establishment » ; si elle dit « Fil », l'anglais dit « feed », pas
 * « thread ».</p>
 *
 * <p>Il vérifie aussi l'inverse, qui compte autant : ce qui ne se traduit JAMAIS
 * -- YeYamo, FCFA -- doit traverser les deux langues inchangé.</p>
 *
 * Exécution :  node scripts/tests/_test_glossary_respected.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('GlossaryRespectedTest');

function lire(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
function aplatir(objet, prefixe = '') {
  const sortie = {};
  for (const [cle, valeur] of Object.entries(objet)) {
    const complete = prefixe ? `${prefixe}.${cle}` : cle;
    if (valeur && typeof valeur === 'object' && !Array.isArray(valeur)) {
      Object.assign(sortie, aplatir(valeur, complete));
    } else {
      sortie[complete] = String(valeur);
    }
  }
  return sortie;
}

const FR = aplatir(JSON.parse(lire('src/i18n/locales/fr.json')));
const EN = aplatir(JSON.parse(lire('src/i18n/locales/en.json')));
const GLOSSAIRE = lire('src/i18n/GLOSSARY.md');

/**
 * Les couples imposés : si le français emploie l'un des termes, l'anglais doit
 * employer l'un des équivalents, et JAMAIS l'un des contresens listés.
 */
const COUPLES = [
  { fr: /\bétablissements?\b/i, en: /\bvenues?\b/i, interdit: /\bestablishments?\b/i, nom: 'Établissement → venue' },
  { fr: /\bfil\b/i, en: /\bfeeds?\b/i, interdit: /\bthreads?\b|\bwire\b/i, nom: 'Fil → feed' },
  { fr: /\barrondissements?\b/i, en: /\bsubdivisions?\b/i, interdit: /\bdistricts?\b|\bboroughs?\b/i, nom: 'Arrondissement → subdivision' },
  { fr: /\btableau de bord\b/i, en: /\bdashboard\b/i, interdit: /\bboard table\b/i, nom: 'Tableau de bord → dashboard' },
  { fr: /à régler sur place/i, en: /to pay on site/i, interdit: /\bto settle on site\b/i, nom: 'à régler sur place → to pay on site' },
];

/**
 * Ce qui ne se traduit jamais, et doit donc apparaître à l'identique.
 *
 * <p>FCFA n'y figure PAS, et c'est délibéré : il ne vit dans aucun dictionnaire.
 * `formatAmount` l'ajoute dans le code, une fois pour les deux langues, ce qui
 * est la bonne place -- une monnaie n'est pas un texte d'interface. Un scénario
 * dédié le vérifie dans `format.ts`.</p>
 */
const INTRADUISIBLES = [
  { motif: /\bYeYamo\b/, nom: 'YeYamo' },
];

scenario('Le glossaire existe et porte ses sections', (check) => {
  check('le fichier est là', GLOSSAIRE.length > 0);
  for (const section of ['## Les termes', 'Ce qui ne se traduit JAMAIS', 'Les règles d’écriture']) {
    check(`il porte « ${section.replace(/^#+ /, '')} »`, GLOSSAIRE.includes(section), section);
  }
  check('et il dit pourquoi les régions n’ont pas de clé',
    /localizedNames/.test(GLOSSAIRE) && /areaName/.test(GLOSSAIRE));
});

scenario('Les termes du glossaire sont traduits comme il le dit', (check) => {
  for (const { fr, en, interdit, nom } of COUPLES) {
    const concernees = Object.keys(FR).filter((cle) => fr.test(FR[cle]) && cle in EN);
    const fautives = concernees.filter((cle) => interdit.test(EN[cle]));
    check(`${nom} — aucun contresens`, fautives.length === 0,
      fautives.slice(0, 5).map((cle) => `${cle}: ${EN[cle]}`).join(' | '));
    /*
     * Quand le terme apparaît, l'équivalent doit apparaître aussi. Une clé qui
     * paraphrase est tolérée : ce qui est refusé, c'est le contresens ci-dessus.
     * On exige donc l'équivalent sur AU MOINS une clé, pour que la règle soit
     * réellement exercée plutôt que vide.
     */
    if (concernees.length > 0) {
      check(`${nom} — l’équivalent est employé`,
        concernees.some((cle) => en.test(EN[cle])),
        `${concernees.length} clé(s) concernée(s)`);
    }
  }
});

scenario('Ce qui ne se traduit jamais traverse les deux langues', (check) => {
  for (const { motif, nom } of INTRADUISIBLES) {
    const enFrancais = Object.keys(FR).filter((cle) => motif.test(FR[cle]) && cle in EN);
    const perdus = enFrancais.filter((cle) => !motif.test(EN[cle]));
    check(`${nom} — jamais perdu en anglais`, perdus.length === 0,
      perdus.slice(0, 5).map((cle) => `${cle}: ${EN[cle]}`).join(' | '));
    check(`${nom} — et il est bien présent quelque part`, enFrancais.length > 0,
      String(enFrancais.length));
  }
});

scenario('FCFA vit dans le formateur, pas dans les dictionnaires', (check) => {
  const format = lire('src/features/language/format.ts');
  check('le formateur ajoute FCFA', /FCFA/.test(format));
  check('et il le fait pour les deux langues',
    /return `\$\{formatNumber\(Math\.round\(value\), language\)\} FCFA`/.test(format));
  /*
   * Une clé qui porterait « FCFA » serait un doublon : deux endroits où changer
   * la monnaie le jour où une seconde apparaît.
   */
  const doublons = Object.keys(FR).filter((cle) => /\bFCFA\b/.test(FR[cle]));
  check('aucune clé ne porte la monnaie', doublons.length === 0, doublons.join(', '));
});

scenario('Aucune orthographe fautive du nom du produit', (check) => {
  /*
   * « Yeyamo » avec un y minuscule traînait dans plusieurs écrans avant ce lot.
   * Le nom s'écrit YeYamo, avec deux majuscules, dans les deux langues.
   */
  const fautives = [];
  for (const [langue, table] of [['fr', FR], ['en', EN]]) {
    for (const [cle, valeur] of Object.entries(table)) {
      if (/\bYeyamo\b/.test(valeur) || /\byeYamo\b/.test(valeur)) fautives.push(`${langue}:${cle}`);
    }
  }
  check('toujours « YeYamo »', fautives.length === 0, fautives.slice(0, 8).join(', '));
});

scenario('Les régions n’ont AUCUNE clé de dictionnaire', (check) => {
  /*
   * Elles viennent du serveur, par `localizedNames`. En poser ici dupliquerait
   * une donnée et ferait diverger le mobile du serveur.
   */
  const REGIONS = ['Adamaoua', 'Extrême-Nord', 'Nord-Ouest', 'Sud-Ouest', 'Far North', 'Adamawa'];
  const fautives = [];
  for (const [langue, table] of [['fr', FR], ['en', EN]]) {
    for (const [cle, valeur] of Object.entries(table)) {
      if (REGIONS.some((region) => valeur === region)) fautives.push(`${langue}:${cle}=${valeur}`);
    }
  }
  check('aucun nom de région en dictionnaire', fautives.length === 0, fautives.join(', '));
  check('et l’utilitaire qui les lit existe',
    fs.existsSync(path.join(PROJECT_ROOT, 'src/features/country/area-name.ts')));
});

runAll();
