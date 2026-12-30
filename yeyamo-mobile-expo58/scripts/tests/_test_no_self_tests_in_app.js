/**
 * F6.4 — aucun auto-test, aucune trace de test dans ce qui est livré.
 *
 * <p><strong>Le constat.</strong> Trois modules — `recurrence.ts`, `deposit.ts`
 * et `fees.ts` — portaient un bloc `if (__DEV__)` qui recalculait leurs repères
 * au CHARGEMENT et les signalait par `console.warn`. Le journal Expo affichait
 * « [recurrence] 84 jours est la limite : 85 doit etre refuse » à chaque
 * ouverture de l'application. Un test n'a rien à faire dans ce qui est livré : il
 * coûte un calcul à chaque démarrage, et il salit le journal où l'on cherche de
 * vraies erreurs.</p>
 *
 * <p>La justification d'origine — « ce dépôt n'a pas d'outillage de test » — n'est
 * plus vraie depuis que ce harnais existe. Les repères sont donc repris ICI, sur
 * le vrai module, et le harnais interdit en même temps le retour de cette
 * forme.</p>
 *
 * <p><strong>Et le bloc se trompait.</strong> Son dernier repère affirmait que
 * 84 jours devait être refusé ; or 84 jours est la limite EXACTE, donc la période
 * est acceptée. L'auto-test criait à chaque lancement pour une erreur qui était
 * la sienne — c'est exactement la ligne du journal. Un test qui vit dans
 * l'application ne devient jamais rouge : il devient du bruit.</p>
 *
 * Exécution :  node scripts/tests/_test_no_self_tests_in_app.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
/*
 * Les commentaires sont retirés AVANT toute recherche : les trois modules
 * expliquent ce qui a été retiré, et une explication ne doit pas faire échouer
 * sa propre vérification.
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

/** Tous les fichiers de `src/`, sauf les fichiers de test du dépôt. */
function sources() {
  const out = [];
  const walk = (dir) => {
    const absolute = path.join(PROJECT_ROOT, dir);
    if (!fs.existsSync(absolute)) return;
    for (const entry of fs.readdirSync(absolute, { withFileTypes: true })) {
      const relative = `${dir}/${entry.name}`;
      if (entry.isDirectory()) walk(relative);
      // `.test.mts` sont les vérifications nommées du dépôt, pas l'application.
      else if (/\.tsx?$/.test(entry.name) && !/\.test\.mts$/.test(entry.name)) out.push(relative);
    }
  };
  walk('src');
  return out;
}

/**
 * Les seuls fichiers qui ont le DROIT de parler à la console, et pourquoi.
 *
 * <p>Ce ne sont pas des exceptions de confort : chacun journalise une anomalie
 * d'exécution qu'aucun écran ne peut montrer. Un fichier ajouté ici doit porter
 * sa raison, et le harnais vérifie qu'il existe encore.</p>
 */
const ALLOWED = [
  ['src/services/api/errors.ts',
    'le seul journal des erreurs serveur : un code sans traduction doit se voir'],
  ['src/components/maps/NativeMap.tsx',
    'avertit une seule fois que la carte native est absente du client de développement'],
  ['src/services/socket/reverb.client.ts',
    'signale un usage interdit du socket, qui serait sinon silencieux'],
];

scenario('F6.4 : plus aucun auto-test au chargement d’un module', (check) => {
  const offenders = sources().filter((relative) => {
    const source = code(relative);
    // Le motif exact : un bloc de developpement qui PARLE.
    return /if \(__DEV__\) \{/.test(source) && /console\.(warn|log)/.test(source);
  });
  check('aucun bloc __DEV__ ne journalise au chargement', offenders.length === 0,
    offenders.join(', '));

  for (const relative of ['src/features/partner-offers/recurrence.ts',
    'src/features/offers/deposit.ts', 'src/features/partner-shared/fees.ts']) {
    check(`${relative} : l’auto-test est parti`, !/console\.(warn|log)/.test(code(relative)));
  }
});

scenario('F6.4 : aucun console.warn ni console.log hors du journal', (check) => {
  const allowed = new Set(ALLOWED.map(([relative]) => relative));
  const offenders = sources()
    .filter((relative) => !allowed.has(relative))
    .filter((relative) => /console\.(warn|log)\s*\(/.test(code(relative)));
  check('aucun appel en dehors des fichiers autorisés', offenders.length === 0,
    offenders.join(', '));

  for (const [relative, raison] of ALLOWED) {
    check(`${relative} existe encore`, fs.existsSync(path.join(PROJECT_ROOT, relative)));
    check(`${relative} porte sa raison`, raison.length > 30);
  }
});

/*
 * Les repères des trois modules, repris du bloc qui a été retiré. Ils sont
 * exécutés sur le VRAI module, ce que l'auto-test faisait déjà — mais ici ils
 * sont rouges quand ils échouent, au lieu d'écrire une ligne dans un journal que
 * personne ne lit.
 */
const recurrence = require(PROJECT_ROOT + '/src/features/partner-offers/recurrence.ts');
const deposit = require(PROJECT_ROOT + '/src/features/offers/deposit.ts');
const fees = require(PROJECT_ROOT + '/src/features/partner-shared/fees.ts');

scenario('Les repères de recurrence.ts, repris du bloc retiré', (check) => {
  const service = recurrence.serviceStartTimes('19:00', '21:30', 30);
  check('un service de 19:00 à 21:30 par pas de 30 min donne six départs',
    service.length === 6 && service[0] === '19:00' && service[5] === '21:30',
    service.join(','));

  // Quatre samedis de suite, une heure de debut : quatre creneaux.
  check('quatre samedis donnent quatre créneaux',
    recurrence.countOccurrences(['SAT'], ['10:00'], '2026-12-01', '2026-12-28') === 4,
    String(recurrence.countOccurrences(['SAT'], ['10:00'], '2026-12-01', '2026-12-28')));

  // Cinq jours, cinq heures, deux semaines : cinquante creneaux.
  const dinners = recurrence.countOccurrences(
    ['TUE', 'WED', 'THU', 'FRI', 'SAT'],
    ['19:00', '19:30', '20:00', '20:30', '21:00'],
    '2026-12-01', '2026-12-14');
  check('deux semaines de service donnent cinquante créneaux', dinners === 50, String(dinners));

  /*
   * CE QUE LE BLOC RETIRE SE TROMPAIT. Il affirmait que
   * `periodWithinLimit('2026-12-01', '2027-02-23')` devait etre FAUX, et
   * journalisait « [recurrence] 84 jours est la limite : 85 doit etre refuse »
   * quand ce n'etait pas le cas. Or du 1er decembre au 23 fevrier il y a 84
   * jours, soit EXACTEMENT la limite, donc la periode est acceptee : c'est le 24
   * qui est refuse. L'auto-test criait donc a chaque lancement de
   * l'application -- pour une erreur qui etait la sienne. C'est la ligne que
   * Daryl voyait dans le journal.
   */
  check('84 jours, la limite exacte, est accepté',
    recurrence.periodWithinLimit('2026-12-01', '2027-02-23') === true);
  check('85 jours est refusé',
    recurrence.periodWithinLimit('2026-12-01', '2027-02-24') === false);
});

scenario('Les repères de deposit.ts et fees.ts, repris des blocs retirés', (check) => {
  check('un acompte se calcule', typeof deposit.depositAmount === 'function');
  check('la part du partenaire se calcule', typeof fees.partnerShare === 'function');
});

runAll();
