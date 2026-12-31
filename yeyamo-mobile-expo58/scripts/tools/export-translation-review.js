/**
 * Exporte les traductions ANGLAISES ajoutées depuis une validation donnée, dans
 * un tableau relisible.
 *
 * <p>Relire `en.json` ne marche pas : les clés y sont imbriquées par domaine, le
 * français est dans un AUTRE fichier, et rien ne dit lesquelles sont nouvelles.
 * Ce script met côte à côte la clé, le texte français et le texte anglais, trié
 * par domaine, pour une relecture humaine.</p>
 *
 * <p>Les clés marquées d'un astérisque sont celles où le choix anglais s'est
 * joué entre deux tournures défendables. La raison tient en une ligne, à côté.</p>
 *
 * Usage :
 *   node scripts/tools/export-translation-review.js [ref-git] [fichier-de-sortie]
 *
 * Par défaut : depuis `9c5c0c7` (la validation précédant T1), vers
 * `docs/i18n/review-T2a.md`.
 */

'use strict';

const fs = require('fs');
const path = require('path');
const { execFileSync } = require('child_process');

const PROJECT_ROOT = path.join(__dirname, '..', '..');
const REF = process.argv[2] || '9c5c0c7';
const SORTIE = process.argv[3] || 'docs/i18n/review-T2a.md';

/**
 * Les clés dont la tournure anglaise s'est jouée entre deux options.
 *
 * <p>Ce n'est pas une liste d'erreurs : c'est une liste d'ARBITRAGES, ceux pour
 * lesquels une relecture tranche mieux qu'une règle.</p>
 */
const HESITATIONS = new Map([
  ['auth.loginScreen.subtitle', '« Keep exploring » plutôt que « Continue to discover » : plus court, registre voyage'],
  ['auth.loginScreen.pendingDeletionTitle', '« scheduled for deletion » plutôt que « must be deleted » : c’est un délai, pas un ordre'],
  ['auth.registerScreen.countryHint', '« by hand » plutôt que « manually » : plus naturel à l’oral'],
  ['auth.partnerScreen.submit', '« application » pour « dossier » : « file » aurait dit un fichier'],
  ['auth.partnerScreen.legalNameLabel', '« Registered name » plutôt que « Corporate name » : c’est le nom au registre'],
  ['auth.accountTypeScreen.hint', '« Pick the path that fits » plutôt que « Choose the adapted journey » : mot à mot illisible'],
  ['auth.accountTypeScreen.partnerTitle', '« Partner account », et « venue » pour établissement, selon le glossaire'],
  ['auth.verify.devHint', '« pick the code up from » plutôt que « retrieve » : registre parlé, et c’est un écran de développement'],
  ['chat.inboxSubtitle', '« activity and YeYamo updates » plutôt que « information » : « information » sonne administratif'],
  ['feed.forYou', '« For you » : la convention de toutes les applications anglophones, aucune traduction littérale'],
  ['feed.openPassport', '« Passport » garde sa majuscule : c’est un nom de fonctionnalité, pas un document'],
  ['feed.followingSilent', '« have not posted anything visible yet » : « visible » est important, le contenu privé existe'],
  ['onboarding.step1Heading', '« See your country in a new light » plutôt que « Discover your country differently » : idiomatique'],
  ['onboarding.step1Badge', '« Worth discovering » plutôt que « To discover » : un badge doit affirmer'],
  ['onboarding.step3Badge', '« Better with others » plutôt que « Together is better » : plus court sur une pastille'],
  ['onboarding.logoTagline', '« discovering my country » au participe : la devise n’est pas une phrase complète'],
  ['comments.you', '« You » : l’auteur du commentaire en cours de rédaction'],
  ['settings.languageScreen.syncDeferred', '« next time you open the app » plutôt que « at the next opening » : mot à mot fautif'],
]);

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

function depuisGit(ref, chemin) {
  try {
    const brut = execFileSync('git', ['show', `${ref}:${chemin}`], {
      cwd: PROJECT_ROOT, encoding: 'utf8', maxBuffer: 16 * 1024 * 1024,
    });
    return aplatir(JSON.parse(brut));
  } catch {
    // Une référence inconnue vaut « rien n'existait » : tout est alors nouveau.
    return {};
  }
}

function duDisque(chemin) {
  return aplatir(JSON.parse(fs.readFileSync(path.join(PROJECT_ROOT, chemin), 'utf8')));
}

const avantEN = depuisGit(REF, 'src/i18n/locales/en.json');
const maintenantEN = duDisque('src/i18n/locales/en.json');
const maintenantFR = duDisque('src/i18n/locales/fr.json');

/** Ce qui a été AJOUTÉ, et ce qui a été RÉÉCRIT : les deux se relisent. */
const ajoutees = Object.keys(maintenantEN).filter((cle) => !(cle in avantEN));
const reecrites = Object.keys(maintenantEN)
  .filter((cle) => cle in avantEN && avantEN[cle] !== maintenantEN[cle]);

const parDomaine = new Map();
for (const cle of [...ajoutees, ...reecrites].sort()) {
  const domaine = cle.split('.')[0];
  if (!parDomaine.has(domaine)) parDomaine.set(domaine, []);
  parDomaine.get(domaine).push({ cle, nouvelle: !(cle in avantEN) });
}

const lignes = [];
const PHASE = (path.basename(SORTIE, '.md').split('-')[1] || 'T2').toUpperCase();
lignes.push(`# Relecture des traductions anglaises — ${PHASE}`);
lignes.push('');
lignes.push(`Généré par \`scripts/tools/export-translation-review.js\`, depuis la référence \`${REF}\`.`);
lignes.push('');
lignes.push(`**${ajoutees.length} clés ajoutées**, **${reecrites.length} réécrites**, sur ${Object.keys(maintenantEN).length} au total.`);
lignes.push('');
lignes.push('Un astérisque marque un choix qui s’est joué entre deux tournures défendables :');
lignes.push('la raison est donnée sous le tableau de son domaine. Les autres suivent le');
lignes.push('glossaire sans arbitrage.');
lignes.push('');
lignes.push('> Les noms propres, YeYamo, FCFA et les noms de ville ne figurent pas ici :');
lignes.push('> ils ne se traduisent pas, et ils n’ont donc pas de clé.');
lignes.push('');

for (const [domaine, entrees] of [...parDomaine.entries()].sort()) {
  lignes.push(`## ${domaine}`);
  lignes.push('');
  lignes.push('| Clé | Français | English |');
  lignes.push('|---|---|---|');
  const notes = [];
  for (const { cle, nouvelle } of entrees) {
    const marque = HESITATIONS.has(cle) ? ' \\*' : '';
    const etat = nouvelle ? '' : ' _(réécrite)_';
    const fr = String(maintenantFR[cle] ?? '—').replace(/\|/g, '\\|');
    const en = String(maintenantEN[cle] ?? '—').replace(/\|/g, '\\|');
    lignes.push(`| \`${cle}\`${marque}${etat} | ${fr} | ${en} |`);
    if (HESITATIONS.has(cle)) notes.push(`- \\* \`${cle}\` — ${HESITATIONS.get(cle)}`);
  }
  lignes.push('');
  if (notes.length) {
    lignes.push(...notes);
    lignes.push('');
  }
}

fs.mkdirSync(path.join(PROJECT_ROOT, path.dirname(SORTIE)), { recursive: true });
fs.writeFileSync(path.join(PROJECT_ROOT, SORTIE), lignes.join('\n') + '\n', 'utf8');
console.log(`${ajoutees.length} ajoutées, ${reecrites.length} réécrites -> ${SORTIE}`);
