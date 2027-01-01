/**
 * AP 2.2 — La suggestion d'un lieu : le champ fautif est nommé, et l'étape qui
 * le porte s'ouvre.
 *
 * <p><strong>Ce que la production a montré.</strong> Trois suggestions refusées
 * en 400 — « Hôtel Mont Fébé, Yaoundé », « Rond-point Deido, Douala »,
 * « Carrefour Warda » — avec, à l'écran, « Cette adresse n'est pas valide. ».
 * Aucune des trois n'avait un problème d'adresse : `PlaceSuggestionRequest`
 * n'impose sur `address` qu'un {@code @NotBlank @Size(max = 500)}, et les trois
 * textes le respectent. C'est `validateGeography` qui rejetait un IDENTIFIANT
 * administratif, sans dire lequel.</p>
 *
 * Exécution :  node scripts/tests/_test_place_suggestion_fields.js
 */

'use strict';

const assert = require('assert');
const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('AP 2.2 — suggestion de lieu');

const { suggestionFieldTarget, suggestionSubmissionProblem } =
  require(PROJECT_ROOT + '/src/features/places/suggestion-fields.ts');

function read(relative) {
  return require('./_i18n_phrase').sourceFr(fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8')).replace(/\r\n/g, '\n');
}
function serverCode(relative) {
  return fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
function strip(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}
function code(relative) { return strip(read(relative)); }

// ---------------------------------------------------------------------------
// SuggestionErrorOpensTheFaultyStepTest
// ---------------------------------------------------------------------------

scenario('Chaque champ du serveur mène à l’étape qui le porte', (check) => {
  const expected = {
    name: '/(create)/suggest-place-step1',
    category: '/(create)/suggest-place-step1',
    countryCode: '/(create)/suggest-place-step2',
    administrativeAreaId: '/(create)/suggest-place-step2',
    cityId: '/(create)/suggest-place-step2',
    localityId: '/(create)/suggest-place-step2',
    address: '/(create)/suggest-place-step2',
    latitude: '/(create)/suggest-place-step2',
    longitude: '/(create)/suggest-place-step2',
    description: '/(create)/suggest-place-details',
  };
  Object.entries(expected).forEach(([field, route]) => {
    const target = suggestionFieldTarget(field);
    check(`${field} → ${route}`, Boolean(target) && target.route === route);
  });
  check('les trois identifiants portent des noms DISTINCTS à l’écran',
    new Set([
      suggestionFieldTarget('administrativeAreaId').field,
      suggestionFieldTarget('cityId').field,
      suggestionFieldTarget('localityId').field,
    ]).size === 3);
  check('et ce ne sont pas « Adresse »',
    ['administrativeAreaId', 'cityId', 'localityId']
      .every((field) => suggestionFieldTarget(field).field !== 'Adresse'));
});

scenario('Un champ inconnu ne fabrique pas d’étape', (check) => {
  [null, undefined, '', '   ', 'saleConfigurationId', 'region_id'].forEach((field) => {
    check(`${JSON.stringify(field)} ne rend rien`, suggestionFieldTarget(field) === null);
  });
});

scenario('Le bandeau nomme le champ, et le message vient du serveur', (check) => {
  const problem = suggestionSubmissionProblem("Cette adresse n'est pas valide.", {
    administrativeAreaId: 'Cette zone administrative est introuvable (e2b1…).',
  });
  check('le message du serveur l’emporte', problem.message.startsWith('Cette zone administrative'));
  check('et il ne parle plus d’adresse', !/adresse n'est pas valide/.test(problem.message));
  check('l’étape est celle de la localisation', problem.target.route === '/(create)/suggest-place-step2');
  check('le champ est nommé', problem.target.field === 'Zone administrative');
});

scenario('Sans champ nommé, la traduction du code est conservée', (check) => {
  const bare = suggestionSubmissionProblem("Cette adresse n'est pas valide.", undefined);
  check('le message ne change pas', bare.message === "Cette adresse n'est pas valide.");
  check('et aucune étape n’est promise', bare.target === null);

  const unknown = suggestionSubmissionProblem('Message générique.', { saleConfigurationId: 'Introuvable.' });
  check('un champ hors table ne détourne pas le bandeau', unknown.message === 'Message générique.');
  check('ni ne promet d’étape', unknown.target === null);
});

scenario('Un champ vide côté serveur retombe sur la traduction', (check) => {
  const problem = suggestionSubmissionProblem('Message générique.', { cityId: '   ' });
  check('le message reste lisible', problem.message === 'Message générique.');
  check('mais l’étape est quand même ouverte', problem.target.field === 'Ville');
});

// ---------------------------------------------------------------------------
// L'écran lit bien ce verdict
// ---------------------------------------------------------------------------

scenario('L’écran de relecture branche le verdict du serveur', (check) => {
  const review = code('src/app/(create)/suggest-place-review.tsx');
  check('il lit les champs de l’erreur', /normalizeApiError\(submissionError\)\.fieldErrors/.test(review));
  check('il passe par la règle partagée', /suggestionSubmissionProblem\(/.test(review));
  check('et il ouvre l’étape nommée', /router\.push\(errorTarget\.route\)/.test(review));
  check('le bouton nomme le champ ET l’étape',
    /correctV0StepV1.*v0: errorTarget\.field, v1: errorTarget\.step/.test(review));
  check('la cible est remise à zéro à chaque envoi', /setErrorTarget\(null\)/.test(review));
});

scenario('L’adresse n’est jamais rognée', (check) => {
  // Aucune des trois surfaces qui affichent l'adresse ne la coupe.
  [
    'src/app/(create)/suggest-place-review.tsx',
    'src/app/(create)/suggest-place-step2.tsx',
    'src/app/(profile)/place-suggestions.tsx',
  ].forEach((screen) => {
    check(`${screen} n’impose aucune limite de lignes`, !/numberOfLines/.test(code(screen)));
  });
  check('et la saisie accepte plusieurs lignes',
    /label="Adresse ou indication \*"[\s\S]{0,200}multiline/.test(code('src/app/(create)/suggest-place-step2.tsx')));
});

// ---------------------------------------------------------------------------
// Le serveur, qui est la source de ces champs
// ---------------------------------------------------------------------------

scenario('Le serveur nomme bien les trois identifiants', (check) => {
  const service = serverCode(
    'place-service/src/main/java/com/yeyamo_mobile/api/place_service/service/PlaceSuggestionService.java');
  ['administrativeAreaId', 'cityId', 'localityId'].forEach((field) => {
    check(`${field} est nommé dans les détails`, new RegExp(`"${field}"`).test(service));
  });
  check('chaque contrôle est isolé', /validateGeographyField\(/.test(service));
  check('le message ne reprend jamais celui de country-service',
    !/getMessage\(\)/.test(service.slice(service.indexOf('validateGeographyField'),
      service.indexOf('validateGeographyField') + 1600)));

  const exception = serverCode(
    'place-service/src/main/java/com/yeyamo_mobile/api/place_service/exception/ApiException.java');
  check('l’exception porte les détails', /List<[\w.]*FieldErrorResponse> details/.test(exception));
  const handler = serverCode(
    'place-service/src/main/java/com/yeyamo_mobile/api/place_service/exception/GlobalExceptionHandler.java');
  check('et le gestionnaire les renvoie', /getDetails\(\)/.test(handler));
});

scenario('L’application sait lire « details » depuis longtemps', () => {
  // La lecture existait déjà : c'est le serveur qui ne remplissait rien.
  const errors = code('src/services/api/errors.ts');
  assert.ok(/Array\.isArray\(body\?\.details\)/.test(errors));
  assert.ok(/text\(detail\?\.field\)/.test(errors));
});

runAll();
