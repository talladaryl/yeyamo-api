/**
 * T2-B 2.1 et 2.2 — les formulaires.
 *
 * <p>Constat de Daryl : « Type de lieu » fait doublon avec la catégorie, et le
 * bouton « Continuer » est caché par le clavier ouvert.</p>
 *
 * <p>Causes lues dans le code :</p>
 * <ol>
 *   <li>`(partner)/add-place-step1.tsx` demandait une « Catégorie » prise dans le
 *       référentiel PUIS un « Type de lieu » pris dans une liste écrite en dur
 *       dans l'écran — OBLIGATOIRE, et que l'étape 4 n'envoyait nulle part.</li>
 *   <li>Les quatre étapes du lieu partenaire posaient leur bouton dans une barre
 *       `absolute bottom-0` : une vue absolue ne se décale PAS quand le clavier
 *       s'ouvre, quel que soit le `KeyboardAvoidingView` qui l'entoure. Les
 *       étapes 2, 3 et 4 n'en avaient même aucun.</li>
 * </ol>
 *
 * <p>`YeyamoFormScreen` existait déjà et résolvait exactement cela ; ces quatre
 * écrans étaient les seuls du parcours de création à ne pas l'utiliser.</p>
 *
 * Exécution :  node scripts/tests/_test_form_footer.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
function code(relative) {
  return read(relative)
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}
function serverCode(relative) {
  return fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8')
    .replace(/\r\n/g, '\n')
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}

/** Tous les écrans de formulaire à étapes du parcours de création. */
const STEP_FORMS = [
  'src/app/(partner)/add-place-step1.tsx',
  'src/app/(partner)/add-place-step2.tsx',
  'src/app/(partner)/add-place-step3.tsx',
  'src/app/(partner)/add-place-step4.tsx',
  'src/app/(create)/suggest-place-step1.tsx',
  'src/app/(create)/suggest-place-step2.tsx',
  'src/app/(create)/suggest-place-details.tsx',
  'src/app/(create)/suggest-place-review.tsx',
  'src/app/(create)/event.tsx',
  'src/app/(create)/event-location.tsx',
  'src/app/(create)/event-organization.tsx',
  'src/app/(create)/event-settings.tsx',
  'src/app/(create)/event-review.tsx',
  'src/app/(create)/culture-contribution.tsx',
  'src/app/(create)/artwork/basic-information.tsx',
  'src/app/(create)/artwork/culture.tsx',
];

// ---------------------------------------------------------------------------
// 2.1 — le type déduit
// ---------------------------------------------------------------------------

scenario('« Type de lieu » a disparu des deux parcours', (check) => {
  check('du parcours partenaire', !/Type de lieu/.test(code('src/app/(partner)/add-place-step1.tsx')));
  check('du parcours de suggestion', !/Type de lieu/.test(code('src/app/(create)/suggest-place-step1.tsx')));
  check('de la revue de suggestion', !/label="Type"/.test(code('src/app/(create)/suggest-place-review.tsx')));
  check('la liste écrite en dur a disparu',
    !/'Hébergement', 'Restaurant', 'Site culturel'/.test(code('src/app/(partner)/add-place-step1.tsx')));
  check('il n\'est plus envoyé au serveur',
    !/placeType: placeForm\.type/.test(code('src/app/(create)/suggest-place-review.tsx')));
});

scenario('Le serveur déduit le type de la catégorie, en un seul endroit', (check) => {
  const types = serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/domain/PlaceTypes.java');
  check('la table existe', /BY_CATEGORY/.test(types));
  check('elle couvre les six catégories de référence',
    ['hotel', 'restaurant', 'culture', 'loisir', 'commerce', 'nature']
      .every((slug) => types.includes(`Map.entry("${slug}"`)));
  check('une catégorie inconnue ne produit rien', /return BY_CATEGORY\.get\(key\);/.test(types));

  const suggestions = serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/service/PlaceSuggestionService.java');
  check('la suggestion l\'utilise', /PlaceTypes\.resolve\(/.test(suggestions));
});

// ---------------------------------------------------------------------------
// 2.2 — le pied partagé
// ---------------------------------------------------------------------------

scenario('Chaque formulaire à étapes utilise le pied partagé', (check) => {
  const missing = STEP_FORMS.filter((file) => !code(file).includes('YeyamoFormScreen'));
  check('aucun formulaire à étapes sans le pied partagé', missing.length === 0, missing.join(', '));
});

scenario('Plus aucune barre d\'action en position absolue', (check) => {
  // Une vue `absolute bottom-0` ne se décale pas quand le clavier s'ouvre :
  // c'est exactement le défaut mesuré.
  const offenders = STEP_FORMS.filter((file) => /absolute bottom-0/.test(code(file)));
  check('aucune barre absolue dans un formulaire à étapes', offenders.length === 0, offenders.join(', '));
});

scenario('Le pied partagé reste au-dessus du clavier', (check) => {
  const shell = code('src/components/forms/YeyamoFormScreen.tsx');
  check('la hauteur du clavier est écoutée sur iOS', /keyboardWillChangeFrame/.test(shell));
  check('le pied est décalé d\'autant', /marginBottom: footerKeyboardOffset/.test(shell));
  check('la zone de défilement rétrécit sur Android',
    /behavior=\{Platform\.OS === 'android' \? 'height' : undefined\}/.test(shell));
  check('un appui sur le bouton ne ferme pas d\'abord le clavier',
    /keyboardShouldPersistTaps="always"/.test(shell));
  check('le pied est en flux, pas en absolu', !/absolute/.test(shell));
});

scenario('Les quatre étapes du lieu partenaire ont bien changé de coquille', (check) => {
  for (const step of [1, 2, 3, 4]) {
    const file = `src/app/(partner)/add-place-step${step}.tsx`;
    const source = code(file);
    check(`étape ${step} : coquille partagée`, source.includes('<YeyamoFormScreen'));
    check(`étape ${step} : plus de barre absolue`, !/absolute bottom-0/.test(source));
  }
});

runAll();
