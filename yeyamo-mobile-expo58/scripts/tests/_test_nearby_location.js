/**
 * H2 3.5 — « Près de vous » automatique, et la position arrondie.
 *
 * <p><strong>Deux défauts.</strong> La section n'arrivait qu'après un APPUI sur
 * « Utiliser ma position » : qui ne remarquait pas le bandeau n'avait jamais de
 * lieux proches. Et la position partait BRUTE, à la précision du capteur — une
 * requête « lieux proches » situait donc quelqu'un dans sa rue, alors que le
 * rayon de recherche se compte en kilomètres.</p>
 *
 * <p>Ce harnais tourne contre les VRAIES règles, `coarse-position.ts` et
 * `location-consent.ts`.</p>
 *
 * Execution :  node scripts/tests/_test_nearby_location.js
 */

'use strict';

require('sucrase/register/ts');
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const { createRunner } = require('./_test_bootstrap');

const PROJECT_ROOT = path.join(__dirname, '..', '..');
const code = (relative) => fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');

const { coarsePosition, sameCoarseCell, COARSE_STEP, COARSE_PRECISION_KM } = require(
  PROJECT_ROOT + '/src/features/places/coarse-position.ts');
const { nearbyScope, nearbyScopeLabel, LOCATION_RATIONALE } = require(
  PROJECT_ROOT + '/src/features/explore/location-consent.ts');

const { scenario, runAll } = createRunner('H2 3.5 — position et repli');

// ---- l'arrondi ------------------------------------------------------------

scenario('La position est arrondie à environ un kilomètre', () => {
  // Douala, a la precision du capteur.
  const exact = { latitude: 4.0510564, longitude: 9.7678687 };
  const coarse = coarsePosition(exact);

  assert.deepEqual(coarse, { latitude: 4.05, longitude: 9.77 });
  assert.equal(COARSE_STEP, 0.01);
  // 0,01 degre vaut environ 1,11 km : c'est la precision annoncee.
  assert.ok(Math.abs(COARSE_PRECISION_KM - 1.11) < 0.01);
});

scenario('L’arrondi ne dérive pas sur les cas limites du flottant', () => {
  // `Math.round(4.055 * 100) / 100` rend 4.05 : la cle de cache deviendrait
  // instable d'un appareil a l'autre.
  assert.equal(coarsePosition({ latitude: 4.055, longitude: 9.005 }).latitude, 4.06);
  assert.equal(coarsePosition({ latitude: -4.055, longitude: 0 }).latitude, -4.06);
  assert.equal(coarsePosition({ latitude: 0, longitude: 0 }).longitude, 0);
});

scenario('Une position illisible ne part pas du tout', () => {
  assert.equal(coarsePosition(null), null);
  assert.equal(coarsePosition(undefined), null);
  assert.equal(coarsePosition({ latitude: Number.NaN, longitude: 9.7 }), null);
  assert.equal(coarsePosition({ latitude: Infinity, longitude: 9.7 }), null);
  // Hors de la Terre : une donnee abimee, pas une position.
  assert.equal(coarsePosition({ latitude: 91, longitude: 9.7 }), null);
  assert.equal(coarsePosition({ latitude: 4, longitude: 181 }), null);
});

scenario('Deux relevés du même kilomètre partagent leur réponse', () => {
  // C'est ce qui evite de relancer une requete a chaque metre parcouru.
  assert.ok(sameCoarseCell({ latitude: 4.0510, longitude: 9.7678 }, { latitude: 4.0549, longitude: 9.7701 }));
  assert.ok(!sameCoarseCell({ latitude: 4.051, longitude: 9.767 }, { latitude: 4.091, longitude: 9.767 }));
  assert.ok(!sameCoarseCell(null, { latitude: 4.05, longitude: 9.77 }));
  assert.ok(sameCoarseCell(null, null));
});

scenario('C’est la position arrondie qui part au serveur, et qui sert de clé', () => {
  const hook = code('src/features/places/usePlaces.ts');
  assert.ok(hook.includes('const coarse = coarsePosition(position);'));
  assert.ok(hook.includes('lat: coarse!.latitude'), 'la brute ne doit plus partir');
  assert.ok(hook.includes('lng: coarse!.longitude'));
  assert.ok(!/lat: position!\.latitude/.test(hook));
  // La cle de cache suit l'arrondi : deux releves du meme carre se partagent.
  assert.ok(hook.includes("'nearby', coarse?.latitude ?? null, coarse?.longitude ?? null"));
});

scenario('La position n’est jamais journalisée', () => {
  for (const relative of [
    'src/features/places/coarse-position.ts',
    'src/features/explore/location-consent.ts',
    'src/features/places/usePlaces.ts',
  ]) {
    const source = code(relative);
    const logs = source.split('\n').filter((line) => /console\.(log|warn|info|error)/.test(line));
    assert.deepEqual(logs, [], `${relative} ne doit rien journaliser`);
  }
});

// ---- la demande, une seule fois -------------------------------------------

scenario('La permission est demandée seule, une seule fois', () => {
  const screen = code('src/app/(tabs)/explore.tsx');
  assert.ok(screen.includes('if (await hasAskedForLocation()) return;'),
    'la question ne doit être posée qu’une fois');
  assert.ok(screen.includes('await rememberLocationAsked();'));
  assert.ok(screen.includes('await location.requestLocation();'));
  // Et jamais en mode démonstration, qui n'a pas de serveur derrière.
  assert.ok(screen.includes('if (isDemo || askedForLocation.current) return;'));
});

scenario('La phrase qui précède la demande dit ce qui est fait de la position', () => {
  assert.ok(LOCATION_RATIONALE.includes('les lieux les plus proches'));
  assert.ok(LOCATION_RATIONALE.includes('arrondie'), 'elle doit annoncer l’arrondi');
  assert.ok(/jamais conservée/.test(LOCATION_RATIONALE), 'et la non-conservation');
});

scenario('Le consentement garde la question posée, jamais la position', () => {
  const consent = code('src/features/explore/location-consent.ts');
  assert.ok(!/latitude|longitude/.test(consent), 'aucune coordonnée n’est stockée');
  assert.ok(consent.includes("'true'"), 'un simple drapeau');
});

// ---- le repli --------------------------------------------------------------

scenario('Sans position, le repli est la région puis le pays', () => {
  assert.deepEqual(nearbyScope({ hasPosition: true, regionCode: '02', countryCode: 'CM' }), { kind: 'position' });
  assert.deepEqual(nearbyScope({ hasPosition: false, regionCode: '02', countryCode: 'CM' }),
    { kind: 'region', regionCode: '02' });
  assert.deepEqual(nearbyScope({ hasPosition: false, regionCode: null, countryCode: 'CM' }),
    { kind: 'country', countryCode: 'CM' });
  assert.deepEqual(nearbyScope({ hasPosition: false, regionCode: '   ', countryCode: '  ' }), { kind: 'none' });
});

scenario('Chaque repli dit sur quoi il s’appuie', () => {
  assert.equal(nearbyScopeLabel({ kind: 'position' }, 25), 'Dans un rayon de 25 km autour de vous');
  assert.equal(nearbyScopeLabel({ kind: 'region', regionCode: '02' }, 25), 'Dans votre région');
  assert.equal(nearbyScopeLabel({ kind: 'country', countryCode: 'CM' }, 25), 'Dans votre pays');
  assert.equal(nearbyScopeLabel({ kind: 'none' }, 25), null);
});

scenario('Le lien vers les réglages reste pour qui a refusé', () => {
  const screen = code('src/app/(tabs)/explore.tsx');
  // Refus definitif : un bouton « Reessayer » ne ferait rien, seul le reglage
  // systeme peut rouvrir la permission.
  assert.ok(screen.includes('location.settingsRequired ? location.openSettings()'));
});

runAll();
