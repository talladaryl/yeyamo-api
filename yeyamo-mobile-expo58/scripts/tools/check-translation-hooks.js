/**
 * Verifie qu'un composant qui APPELLE `t` declare bien son crochet.
 *
 * <p><strong>Pourquoi cet outil existe.</strong> Pendant T2, cinq conversions
 * ont casse un fichier sans que ni le compteur de chaines ni le harnais ne le
 * voient : un crochet pose dans une liste de parametres, un `t` employe par un
 * sous-composant qui ne le declare pas, un appel dans une valeur par defaut.
 * Chaque fois, seul `tsc` l'a attrape -- apres coup, et sur un lot entier.</p>
 *
 * <p>Cet outil pose la meme question AVANT, fichier par fichier, et il nomme le
 * composant fautif plutot qu'une ligne et une colonne.</p>
 *
 * Usage :  node scripts/tools/check-translation-hooks.js [dossier-ou-fichier...]
 * Sortie : une ligne par composant fautif. Code de sortie 1 s'il y en a.
 */

'use strict';

const fs = require('fs');
const path = require('path');

const CIBLES = process.argv.slice(2).length ? process.argv.slice(2) : ['src'];

/**
 * Ce qu'un composant doit declarer pour chaque chose qu'il emploie.
 *
 * <p>`(?<![.\w])` exclut `i18n.t(` : les deux fichiers hors composant --
 * `errors.ts` et `datetime.ts` -- gardent la facade a dessein, et un crochet y
 * serait impossible. Sans cette garde, l'outil les signalait tous les deux.</p>
 *
 * <p>Et `areaName` lui-meme recoit `language` en parametre : la fonction qui
 * DEFINIT l'utilitaire n'a pas a declarer un crochet.</p>
 */
const EXIGENCES = [
  {
    emploi: /(?<![.\w])t\(['`]/,
    /*
     * Une EXPRESSION, pas une chaine : plusieurs fichiers du depot ecrivent
     * `const t=useT();` sans espaces autour du signe egal. Chercher la forme
     * espacee signalait a tort `transmission.tsx`, qui la declare pourtant.
     */
    declaration: /\bconst\s+t\s*=\s*useT\(\)/,
    nom: 't',
  },
  {
    emploi: /(?<![.\w])areaName\(/,
    declaration: /\bconst\s+language\s*=\s*useAppLanguage\(\)/,
    nom: 'language',
  },
];

/** Les fichiers qui ne sont pas des composants, et qui sont exemptes nommement. */
const HORS_COMPOSANT = [
  'src/services/api/errors.ts',
  'src/utils/datetime.ts',
  'src/features/country/area-name.ts',
  'src/features/language/format.ts',
];

function fichiers(cible) {
  if (!fs.existsSync(cible)) return [];
  if (!fs.statSync(cible).isDirectory()) {
    return /\.tsx?$/.test(cible) && !/\.(test|spec)\./.test(cible) ? [cible] : [];
  }
  return fs.readdirSync(cible, { withFileTypes: true })
    .flatMap((entry) => fichiers(path.join(cible, entry.name)));
}

/**
 * Les fonctions de premier niveau d'un fichier, avec leurs bornes.
 *
 * <p>Un sous-composant declare APRES son parent n'est pas imbrique dans son
 * corps : chaque fonction de premier niveau a donc sa propre portee, et son
 * propre crochet a declarer.</p>
 */
function fonctions(lignes) {
  const bornes = [];
  lignes.forEach((ligne, index) => {
    const m = /^(?:export (?:default )?)?(?:function|const) (\w+)/.exec(ligne);
    if (m) bornes.push({ nom: m[1], debut: index });
  });
  bornes.push({ nom: null, debut: lignes.length });
  return bornes.slice(0, -1).map((entree, i) => ({
    ...entree,
    fin: bornes[i + 1].debut,
  }));
}

let fautifs = 0;
for (const cible of CIBLES) {
  for (const relative of fichiers(cible)) {
    const normalise = relative.split(path.sep).join('/');
    if (HORS_COMPOSANT.includes(normalise)) continue;
    const lignes = fs.readFileSync(relative, 'utf8').replace(/\r\n/g, '\n').split('\n');
    for (const { nom, debut, fin } of fonctions(lignes)) {
      const corps = lignes.slice(debut, fin).join('\n');
      // Une fonction qui RECOIT le traducteur en parametre n'a pas a le declarer.
      if (/\bt: Traducteur\b|\bt: \(key: string/.test(lignes[debut])) continue;
      for (const { emploi, declaration, nom: quoi } of EXIGENCES) {
        if (emploi.test(corps) && !declaration.test(corps)) {
          console.log(`${relative}:${debut + 1}  ${nom} emploie « ${quoi} » sans le declarer`);
          fautifs += 1;
        }
      }
    }
  }
}
console.log(fautifs === 0 ? 'OK : chaque composant declare ce qu il emploie' : `${fautifs} composant(s) fautif(s)`);
process.exitCode = fautifs === 0 ? 0 : 1;
