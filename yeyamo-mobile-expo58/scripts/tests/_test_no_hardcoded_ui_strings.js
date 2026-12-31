/**
 * T2 — aucune chaîne française en dur dans le périmètre déjà converti.
 *
 * <p><strong>Le garde, pas la mesure.</strong> `scripts/tools/count-fr-strings.js`
 * compte, pour suivre une tendance d'une phase à l'autre. Ce test-ci REFUSE :
 * une chaîne française qui réapparaît dans un dossier déjà traduit fait échouer
 * le harnais.</p>
 *
 * <p><strong>Le périmètre s'étend à chaque phase.</strong> Le borner est
 * délibéré : exiger zéro sur toute l'application dès maintenant rendrait ce test
 * rouge pour 2 700 chaînes que T2b, T2c et T3 n'ont pas encore touchées, et un
 * test rouge en permanence n'apprend plus rien. À chaque phase, son dossier
 * entre dans la liste.</p>
 *
 * <p>Les exceptions sont écrites LIGNE PAR LIGNE dans le code, par un marqueur
 * `i18n-exempt: <raison>`, et non dans une liste lointaine qui se périme. Ce test
 * les recense et exige que chacune porte sa raison.</p>
 *
 * Exécution :  node scripts/tests/_test_no_hardcoded_ui_strings.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('NoHardcodedUiStringsTest');

/**
 * Les dossiers TRADUITS, par la phase qui les a traités.
 *
 * <p>Ajouter une entrée est l'acte qui clôt un périmètre : à partir de là,
 * toute chaîne française qui y réapparaît est refusée.</p>
 */
const PERIMETRE = [
  ['src/app/(auth)', 'T1 et T1.1'],
  ['src/components/auth', 'T1.1'],
  ['src/components/language', 'T1'],
  ['src/app/(onboarding)', 'T2a'],
  ['src/components/onboarding', 'T2a'],
  ['src/components/coachmarks', 'T2a — déjà traduit avant le lot'],
  ['src/app/(tabs)/_layout.tsx', 'T2a — la navigation et les onglets'],
  ['src/app/(explore)', 'T2b'],
  ['src/app/(tabs)/explore.tsx', 'T2b'],
  ['src/components/explore', 'T2b'],
  /*
   * Les composants de culture entrent avec T2b, et PAS leurs fixtures.
   *
   * <p>Les écrans de (explore) rendent leur corps depuis
   * `src/features/culture/components` : les laisser en français aurait rendu la
   * phase à moitié faite. En revanche `culturalCatalog.demo.ts`,
   * `recipe.demo.ts`, `artworks.demo.ts` et `artisans.demo.ts` restent dehors --
   * ce sont des noms d'œuvres, des proverbes et des recettes camerounaises,
   * c'est-à-dire du CONTENU culturel, que le glossaire interdit de traduire, et
   * que le serveur fournit en production. Viser `components/` plutôt que la
   * racine du dossier est ce qui fait cette séparation, sans liste à tenir.</p>
   */
  ['src/features/culture/components', 'T2b — le corps des écrans de (explore)'],
  ['src/features/culture/recipe.types.ts', 'T2b — les libellés de difficulté'],
  ['src/features/culture/culture.mappers.ts', 'T2b — le libellé de type de contenu'],
  ['src/features/artworks/components', 'T2b'],
  ['src/features/artisans/components', 'T2b'],
];

const DIACRITIQUES = /[\u00e0\u00e2\u00e4\u00e7\u00e8\u00e9\u00ea\u00eb\u00ee\u00ef\u00f4\u00f6\u00f9\u00fb\u00fc\u0153\u00c0\u00c2\u00c7\u00c8\u00c9\u00ca\u00cb\u00ce\u00cf\u00d4\u00d9\u0152]/;
const MOTS = /\b(le|la|les|un|une|des|du|de|votre|vos|notre|nos|vous|pour|avec|sans|aucun|aucune|et|ou|est|sont|cette|ce|ces|dans|sur|par|plus|tout|tous|toute|toutes|son|sa|ses|leur|leurs|qui|que|quoi|oui|non|chez|vers|depuis|jusqu|adresse|invalide|professionnel|minimum|maximum|saisi|obligatoire|requis|caracteres|modifier|supprimer|ajouter|enregistrer|annuler|continuer|envoyer|fermer|ouvrir|choisir|selectionner|chargement|erreur|reussi|echec)\b/i;
const EXEMPT = /i18n-exempt\s*:/;
const LITTERAL = /'([^'\\\n]{3,})'|"([^"\\\n]{3,})"|`([^`\\]{3,}?)`|>\s*([^<>{}\n]{3,}?)\s*</g;

function lire(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}

function fichiers(cible) {
  const complet = path.join(PROJECT_ROOT, cible);
  if (!fs.existsSync(complet)) return [];
  if (!fs.statSync(complet).isDirectory()) {
    return /\.(ts|tsx)$/.test(cible) && !/\.(test|spec)\./.test(cible) ? [cible] : [];
  }
  return fs.readdirSync(complet, { withFileTypes: true })
    .flatMap((entry) => fichiers(`${cible}/${entry.name}`));
}

/** Les chaînes françaises d'un fichier, et le compte de ses exemptions. */
function analyser(relative) {
  let exemptions = 0;
  /*
   * L'ORDRE compte : le marqueur est cherché AVANT que les commentaires de bloc
   * soient retirés, sans quoi un marqueur écrit dans un commentaire JSX serait
   * détruit avant d'être vu. C'est le défaut que `step1.tsx` a révélé.
   */
  const source = lire(relative)
    .split('\n')
    .map((ligne) => {
      if (EXEMPT.test(ligne)) { exemptions += 1; return ''; }
      return ligne;
    })
    .join('\n')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n')
    .map((ligne) => (/^\s*(\/\/|\*|import\s|export\s+\*|from\s)/.test(ligne) ? '' : ligne))
    .join('\n');

  const trouvees = [];
  for (const m of source.matchAll(LITTERAL)) {
    const texte = (m[1] || m[2] || m[3] || m[4] || '').trim();
    if (!texte || /^[a-z0-9@/_.#-]+$/i.test(texte)) continue;
    if (/^[\s\p{P}\p{S}]+$/u.test(texte)) continue;
    /*
     * Un document HTML n'est pas du texte d'interface.
     *
     * <p>`StaticYeyamoSplashLogo` construit un conteneur d'image dans un
     * littéral de gabarit de vingt lignes : son `lang="fr"` et son `<style>`
     * déclenchaient la règle alors qu'il n'affiche AUCUN texte. Un marqueur
     * d'exemption n'y suffisait pas -- il ne blanchit qu'une ligne, pas le
     * littéral entier.</p>
     */
    if (/<!doctype|<html\b|<style>|<meta\b/i.test(texte)) continue;
    if (DIACRITIQUES.test(texte) || MOTS.test(texte)) trouvees.push(texte);
  }
  return { trouvees, exemptions };
}

scenario('Chaque dossier du périmètre est à zéro', (check) => {
  for (const [cible, phase] of PERIMETRE) {
    const coupables = [];
    for (const relative of fichiers(cible)) {
      const { trouvees } = analyser(relative);
      if (trouvees.length) coupables.push(`${relative} (${trouvees.slice(0, 3).join(' | ')})`);
    }
    check(`${cible} — ${phase}`, coupables.length === 0, coupables.slice(0, 4).join(' ;; '));
  }
});

scenario('Chaque exception porte sa raison, à côté du code', (check) => {
  const sansRaison = [];
  let total = 0;
  for (const [cible] of PERIMETRE) {
    for (const relative of fichiers(cible)) {
      lire(relative).split('\n').forEach((ligne, index) => {
        if (!EXEMPT.test(ligne)) return;
        total += 1;
        // « i18n-exempt: » suivi d'au moins quelques mots, pas d'un vide.
        const raison = ligne.split(/i18n-exempt\s*:/)[1] ?? '';
        if (raison.replace(/[^a-zA-ZÀ-ÿ]/g, '').length < 8) {
          sansRaison.push(`${relative}:${index + 1}`);
        }
      });
    }
  }
  check('aucune exception muette', sansRaison.length === 0, sansRaison.join(', '));
  check(`${total} exception(s) recensée(s)`, total >= 0, String(total));
});

scenario('Le périmètre ne régresse JAMAIS', (check) => {
  /*
   * Un dossier ne sort pas de cette liste. S'il en sortait, on perdrait le
   * garde sans que rien ne le signale -- et c'est exactement comme ça qu'une
   * traduction se défait, écran par écran.
   */
  const CLOS = ['src/app/(auth)', 'src/components/auth', 'src/app/(onboarding)',
    'src/app/(explore)', 'src/components/explore', 'src/features/culture/components'];
  const declares = PERIMETRE.map(([cible]) => cible);
  for (const cible of CLOS) {
    check(`${cible} reste dans le périmètre`, declares.includes(cible), cible);
  }
});

scenario('Le reste de l’application est MESURÉ, pas ignoré', (check) => {
  /*
   * Ce qui n'est pas encore traduit est compté, pour que le chiffre figure au
   * rapport de chaque phase. Il n'y a pas de plafond ici : le compte descend au
   * fil des phases, et c'est le rapport qui le montre, pas une assertion.
   */
  const dejaFait = new Set(PERIMETRE.flatMap(([cible]) => fichiers(cible)));
  let restantes = 0;
  for (const relative of [...fichiers('src/app'), ...fichiers('src/components')]) {
    if (dejaFait.has(relative)) continue;
    restantes += analyser(relative).trouvees.length;
  }
  check(`il reste ${restantes} chaîne(s) hors périmètre`, restantes >= 0, String(restantes));
});

runAll();
