/**
 * 3b.2 — l'image de couverture des lieux, et l'absence d'image côté explorateur.
 *
 * <p><strong>Décisions appliquées.</strong> D1 : une suggestion d'explorateur ne
 * porte AUCUNE image — ni champ, ni téléversement. D2 : un lieu s'affiche dans
 * Explorer comme un événement — image, nom, catégorie, localité — et, sans image,
 * un visuel de repli plat par catégorie.</p>
 *
 * Execution :  node scripts/tests/_test_place_cover.js
 */

'use strict';

require('sucrase/register/ts');
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const { createRunner } = require('./_test_bootstrap');

const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const read = (relative) => fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
const serverCode = (relative) => fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');

const { placeCoverFallback, categoryLabel, COVERED_CATEGORIES } = require(
  PROJECT_ROOT + '/src/features/places/place-cover.ts');
const { targetIdOf } = require(PROJECT_ROOT + '/src/features/discovery/discovery.navigation.ts');

const colors = { elevated: '#E8EEF5', textMuted: '#6B7A90' };

const { scenario, runAll } = createRunner('3b.2 — couverture des lieux');

// ---- D2 : le repli par catégorie -----------------------------------------

scenario('Chaque catégorie du serveur a son visuel de repli', () => {
  // Les six catégories semées par place-service/V9, et elles seules.
  assert.deepEqual(COVERED_CATEGORIES.sort(),
    ['commerce', 'culture', 'hotel', 'loisir', 'nature', 'restaurant']);

  const seed = serverCode('place-service/src/main/resources/db/migration/V9__seed_core_place_categories.sql');
  for (const slug of COVERED_CATEGORIES) {
    assert.ok(seed.includes(`'${slug}'`), `${slug} doit exister côté serveur`);
    const fallback = placeCoverFallback(slug, colors);
    assert.ok(fallback.icon && fallback.icon !== 'location-outline', `${slug} doit avoir sa propre icône`);
  }
});

scenario('L’icône du repli est celle que le serveur donne à la catégorie', () => {
  // Le repli et le sélecteur doivent parler de la même chose.
  assert.equal(placeCoverFallback('hotel', colors).icon, 'bed');
  assert.equal(placeCoverFallback('restaurant', colors).icon, 'restaurant');
  assert.equal(placeCoverFallback('nature', colors).icon, 'leaf');
  assert.equal(placeCoverFallback('culture', colors).icon, 'color-palette');
});

scenario('Une catégorie inconnue retombe sur l’épingle, jamais sur rien', () => {
  for (const unknown of [null, undefined, '', '   ', 'inconnue']) {
    const fallback = placeCoverFallback(unknown, colors);
    assert.equal(fallback.icon, 'location-outline');
    assert.ok(fallback.accessibilityLabel.includes('sans photo'));
  }
});

scenario('Le repli est PLAT et vient des jetons du thème', () => {
  const fallback = placeCoverFallback('hotel', colors);
  assert.equal(fallback.backgroundColor, colors.elevated, 'jamais une couleur écrite en dur');
  assert.equal(fallback.iconColor, colors.textMuted);

  const source = read('src/features/places/place-cover.ts');
  // La règle de design : aucun dégradé, aucune image téléchargée, aucun emoji.
  assert.ok(!/LinearGradient|gradient/i.test(source));
  assert.ok(!/https?:\/\//.test(source), 'aucune image de remplacement distante');
  assert.ok(!/#[0-9A-Fa-f]{6}/.test(source), 'aucune couleur littérale');
});

scenario('La casse de la catégorie ne change pas le repli', () => {
  assert.equal(placeCoverFallback('HOTEL', colors).icon, 'bed');
  assert.equal(placeCoverFallback(' Restaurant ', colors).icon, 'restaurant');
});

scenario('La carte porte le nom, la catégorie et la localité', () => {
  const card = read('src/components/explore/TrendingPlaceCard.tsx');
  /*
   * T2b.1 : les deux fonctions prennent desormais la LANGUE. Ce que la regle
   * garantit ne change pas -- la carte passe par le module partage et porte bien
   * la categorie a cote de la ville -- donc le motif accepte l'argument, au lieu
   * de figer une signature.
   */
  assert.ok(/placeCoverFallback\(place\.category, colors(, language)?\)/.test(card));
  assert.ok(/\[categoryLabel\(place\.category(, language)?\), place\.city\]\.filter\(Boolean\)\.join\(' · '\)/.test(card),
    'la catégorie manquait : deux lieux de la même ville étaient indistinguables');
  // Un code technique ne s'affiche jamais : « Hôtel », pas « hotel » -- et la
  // langue est maintenant explicite, au lieu de dependre de l'etat du store.
  assert.equal(categoryLabel('hotel', 'fr'), 'Hôtel');
  assert.equal(categoryLabel('hotel', 'en'), 'Hotel');
  assert.equal(categoryLabel('inconnue', 'fr'), '');
});

// ---- 3b.1 b : l'identifiant qui ouvre vraiment la fiche -------------------

scenario('Une carte ouvre le lieu avec l’identifiant de place-service', () => {
  /*
   * `sourceId` vaut « catalog:<assetId> » : c'est l'identifiant du CATALOGUE.
   * « Hôtel Mont Febe » porte 0e6838f8 au catalogue et 30603b89 chez
   * place-service — d'où les 404 répétés de la production.
   */
  assert.equal(
    targetIdOf({ sourceId: 'catalog:0e6838f8-32ab-4904-a3ff-1b1b7a8afbdf', externalId: '30603b89-cb92-4ad2-9586-fdca14e4ed0b' }),
    '30603b89-cb92-4ad2-9586-fdca14e4ed0b',
  );
  // Sans `externalId` — un document projeté avant la migration V5 — on retombe
  // sur l'ancien comportement : mieux vaut l'ancien défaut qu'un écran mort.
  assert.equal(
    targetIdOf({ sourceId: 'catalog:0e6838f8-32ab-4904-a3ff-1b1b7a8afbdf' }),
    '0e6838f8-32ab-4904-a3ff-1b1b7a8afbdf',
  );
  assert.equal(targetIdOf({ sourceId: 'catalog:abc', externalId: '   ' }), 'abc');
});

scenario('La couverture voyage par son IDENTIFIANT, jamais par une URL', () => {
  const migration = serverCode('discovery-service/src/main/resources/db/migration/V5__discovery_external_id_and_cover.sql');
  const statements = migration.split('\n').filter((line) => !line.trim().startsWith('--')).join('\n');
  assert.ok(statements.includes('ADD COLUMN IF NOT EXISTS external_id'), 'idempotente');
  assert.ok(statements.includes('ADD COLUMN IF NOT EXISTS cover_media_id'));
  assert.ok(!/\bDELETE\b|\bTRUNCATE\b/.test(statements), 'elle ne supprime rien');
  assert.ok(!/CREATE INDEX[\s\S]*WHERE/.test(statements), 'aucun index partiel');
  // Une URL signée a une durée de vie : la stocker la rendrait fausse.
  assert.ok(!/url/i.test(statements), 'aucune colonne d’URL');

  const api = read('src/features/explore/explore.api.ts');
  assert.ok(api.includes('item.coverMediaId ? mediaThumbnailUrl(item.coverMediaId) : null'),
    'l’URL est produite à la lecture');
});

// ---- D1 : aucune image dans le parcours de l'explorateur ------------------

scenario('Le parcours de suggestion n’a plus aucune étape d’image', () => {
  const details = read('src/app/(create)/suggest-place-details.tsx');
  for (const forbidden of ['useYeyamoMediaPicker', 'pickFromLibrary', 'captureFromCamera',
    'YeyamoImageFilterEditor', 'media_assets', 'toMediaFormData']) {
    assert.ok(!details.includes(forbidden), `${forbidden} ne doit plus figurer dans l’étape 3`);
  }
  assert.ok(!/Photos et vidéos/.test(details), 'plus de champ média');
});

scenario('Le récapitulatif de la suggestion ne téléverse plus rien', () => {
  const review = read('src/app/(create)/suggest-place-review.tsx');
  assert.ok(!review.includes('uploadMedia'), 'aucun téléversement depuis ce parcours');
  assert.ok(!review.includes('media_assets'));
  assert.ok(review.includes('mediaIds: [],'), 'le champ reste au contrat, vide');
});

runAll();
