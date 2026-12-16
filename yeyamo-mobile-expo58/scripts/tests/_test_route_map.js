/**
 * C6 R2 — l'écran de trajet : trace, distance, formats et replis.
 *
 * <p>Ce que ce harnais fixe : le décodage de la polyligne de Google contre la
 * valeur publiée par Google elle-même, la distance à vol d'oiseau contre un
 * calcul indépendant, les trois formats français, le repli choisi POUR CHAQUE
 * code de refus du serveur, et le fait qu'ouvrir l'écran ne déclenche qu'UN
 * appel — c'est le seul garde-fou de coût qui vive côté application.</p>
 *
 * <p>Tourne contre les VRAIS `utils/polyline.ts`, `features/maps/route-format.ts`,
 * `features/maps/route.api.ts` et `features/maps/directions.ts`. Le transport
 * HTTP est doublé : rien ne part chez Google ni chez le serveur.</p>
 *
 * Execution :  node scripts/tests/_test_route_map.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { apiClient, memory, KEYS, ok, failure, later, createRunner } = require('./_test_bootstrap');

const {
  decodePolyline, haversineMeters, isUsableCoordinate, regionFor,
} = require(PROJECT_ROOT + '/src/utils/polyline.ts');
const {
  formatDistance, formatDuration, routeFallback, estimateDurationSeconds, TRAVEL_MODES,
} = require(PROJECT_ROOT + '/src/features/maps/route-format.ts');
const { fetchRoute, RouteRequestError } = require(PROJECT_ROOT + '/src/features/maps/route.api.ts');
const { routeScreenHref, isUsable } = require(PROJECT_ROOT + '/src/features/maps/directions.ts');

const { scenario, runAll } = createRunner();

const YAOUNDE = { latitude: 3.848, longitude: 11.5021 };
const DOUALA = { latitude: 4.0511, longitude: 9.7679 };

const calls = [];
let handler = () => { throw new Error('aucun gestionnaire'); };
apiClient.defaults.adapter = async (config) => {
  calls.push(config);
  await later();
  return handler(config);
};
memory.set(KEYS.AUTH_TOKEN, 'jeton-de-test');
memory.set(KEYS.SESSION_MODE, 'backend');

const read = (relative) => fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8');

// ─── 1. Le décodage de la polyligne ──────────────────────────────────────────

scenario('La polyligne est décodée comme Google la publie', (check) => {
  // L'exemple de la documentation de Google, dont les trois points sont connus.
  const points = decodePolyline('_p~iF~ps|U_ulLnnqC_mqNvxq`@');
  check('trois points', points.length === 3, String(points.length));
  check('premier point', Math.abs(points[0].latitude - 38.5) < 1e-6 && Math.abs(points[0].longitude + 120.2) < 1e-6,
    JSON.stringify(points[0]));
  check('deuxième point', Math.abs(points[1].latitude - 40.7) < 1e-6 && Math.abs(points[1].longitude + 120.95) < 1e-6,
    JSON.stringify(points[1]));
  check('troisième point', Math.abs(points[2].latitude - 43.252) < 1e-6 && Math.abs(points[2].longitude + 126.453) < 1e-6,
    JSON.stringify(points[2]));
});

scenario('Une trace absente ou cassée rend un tableau vide, jamais une exception', (check) => {
  check('chaîne vide', decodePolyline('').length === 0);
  check('absente', decodePolyline(null).length === 0);
  check('non-chaîne', decodePolyline(undefined).length === 0);
  // Tronquée au milieu d'une valeur : le décodage s'arrête au dernier point entier.
  check('tronquée', Array.isArray(decodePolyline('_p~iF~ps|U_ulL')), 'un tableau quoi qu’il arrive');
});

// ─── 2. La distance à vol d'oiseau ───────────────────────────────────────────

scenario('La distance à vol d’oiseau est juste', (check) => {
  const yaoundeToDouala = haversineMeters(YAOUNDE, DOUALA);
  check('Yaoundé → Douala ≈ 193,7 km', Math.abs(yaoundeToDouala - 193_697) < 300, String(Math.round(yaoundeToDouala)));
  const oneDegree = haversineMeters({ latitude: 0, longitude: 0 }, { latitude: 1, longitude: 0 });
  check('un degré de latitude ≈ 111,2 km', Math.abs(oneDegree - 111_195) < 200, String(Math.round(oneDegree)));
  check('le même point vaut zéro', haversineMeters(YAOUNDE, YAOUNDE) === 0);
  const hundredMeters = haversineMeters(YAOUNDE, { latitude: 3.848, longitude: 11.5031 });
  check('cent mètres restent cent mètres', Math.abs(hundredMeters - 111) < 3, String(Math.round(hundredMeters)));
});

scenario('Une coordonnée hors limites n’est pas utilisable', (check) => {
  check('valide', isUsableCoordinate(YAOUNDE));
  check('latitude hors bornes', !isUsableCoordinate({ latitude: 91, longitude: 0 }));
  check('longitude hors bornes', !isUsableCoordinate({ latitude: 0, longitude: 181 }));
  check('NaN', !isUsableCoordinate({ latitude: Number.NaN, longitude: 0 }));
  check('absente', !isUsableCoordinate(null));
  check('texte', !isUsableCoordinate({ latitude: '3.8', longitude: '11.5' }));
});

scenario('La carte se cadre sur tout le trajet', (check) => {
  const region = regionFor([YAOUNDE, DOUALA]);
  check('centrée entre les deux', Math.abs(region.latitude - 3.94955) < 1e-4, String(region.latitude));
  check('assez large pour les deux', region.longitudeDelta > Math.abs(DOUALA.longitude - YAOUNDE.longitude),
    String(region.longitudeDelta));
  const single = regionFor([YAOUNDE]);
  check('un seul point garde un zoom lisible', single.latitudeDelta >= 0.01, String(single.latitudeDelta));
  check('aucun point : aucune région', regionFor([]) === null);
});

// ─── 3. Les formats français ─────────────────────────────────────────────────

scenario('Les distances sont écrites en français', (check) => {
  check('850 m', formatDistance(847) === '850 m', formatDistance(847));
  check('un petit trajet garde les mètres', formatDistance(120) === '120 m', formatDistance(120));
  check('4,2 km avec une virgule', formatDistance(4_235) === '4,2 km', formatDistance(4_235));
  check('1,0 km juste au-dessus du kilomètre', formatDistance(1_000) === '1,0 km', formatDistance(1_000));
  check('248 km sans décimale', formatDistance(248_000) === '248 km', formatDistance(248_000));
  check('inconnue', formatDistance(null) === '—', formatDistance(null));
});

scenario('Les durées sont écrites en français', (check) => {
  check('12 min', formatDuration(720) === '12 min', formatDuration(720));
  check('arrondi à la minute', formatDuration(745) === '12 min', formatDuration(745));
  check('jamais 0 min', formatDuration(20) === '1 min', formatDuration(20));
  check('1 h 05', formatDuration(3_900) === '1 h 05', formatDuration(3_900));
  check('2 h 00', formatDuration(7_200) === '2 h 00', formatDuration(7_200));
  check('inconnue', formatDuration(undefined) === '—', formatDuration(undefined));
});

scenario('Les deux modes de déplacement sont ceux du produit', (check) => {
  check('deux modes', TRAVEL_MODES.length === 2, String(TRAVEL_MODES.length));
  check('Voiture d’abord', TRAVEL_MODES[0].key === 'DRIVE' && TRAVEL_MODES[0].label === 'Voiture');
  check('puis À pied', TRAVEL_MODES[1].key === 'WALK' && TRAVEL_MODES[1].label === 'À pied');
  // L'estimation de repli : prudente, et annoncée comme estimation par l'écran.
  check('à pied, 1 km ≈ 13 min', formatDuration(estimateDurationSeconds(1_000, 'WALK')) === '13 min',
    formatDuration(estimateDurationSeconds(1_000, 'WALK')));
  check('en voiture, 1 km ≈ 2 min', formatDuration(estimateDurationSeconds(1_000, 'DRIVE')) === '2 min',
    formatDuration(estimateDurationSeconds(1_000, 'DRIVE')));
});

// ─── 4. Le repli, code par code ──────────────────────────────────────────────

scenario('Chaque code de refus choisit son repli', (check) => {
  const limit = routeFallback('ROUTE_LIMIT_REACHED');
  check('budget épuisé : ligne droite', limit.showStraightLine);
  check('budget épuisé : on peut réessayer', limit.retryable);

  const notFound = routeFallback('ROUTE_NOT_FOUND');
  check('aucune route : ligne droite', notFound.showStraightLine);
  check('aucune route : réessayer ne sert à rien', !notFound.retryable);

  const unavailable = routeFallback('ROUTE_UNAVAILABLE');
  check('fournisseur muet : ligne droite', unavailable.showStraightLine);
  check('fournisseur muet : on peut réessayer', unavailable.retryable);

  const invalid = routeFallback('INVALID_REQUEST');
  check('requête invalide : AUCUNE ligne droite', !invalid.showStraightLine,
    'une des deux positions est fausse : il n’y a rien d’honnête à tracer');
  check('requête invalide : réessayer ne sert à rien', !invalid.retryable);

  const unknown = routeFallback('UN_CODE_QUE_PERSONNE_NE_CONNAIT');
  check('code inconnu : traité comme une indisponibilité', unknown.showStraightLine && unknown.retryable);
  check('aucun repli ne parle anglais',
    [limit, notFound, unavailable, invalid, unknown].every((entry) => !/[Uu]navailable|[Nn]ot found/.test(entry.message)));
});

// ─── 5. Un appel, un seul ────────────────────────────────────────────────────

scenario('Ouvrir l’écran ne coûte qu’un appel', async (check) => {
  calls.length = 0;
  handler = (config) => ok(config, {
    distanceMeters: 248_000,
    durationSeconds: 12_600,
    encodedPolyline: '_p~iF~ps|U_ulLnnqC_mqNvxq`@',
    origin: YAOUNDE,
    destination: DOUALA,
  });

  const route = await fetchRoute({ origin: YAOUNDE, destination: DOUALA, mode: 'DRIVE' });

  check('un seul appel', calls.length === 1, String(calls.length));
  check('vers /geo/route', calls[0].url === '/geo/route', String(calls[0].url));
  check('les quatre coordonnées sont passées',
    calls[0].params.originLat === YAOUNDE.latitude && calls[0].params.destinationLng === DOUALA.longitude,
    JSON.stringify(calls[0].params));
  check('le mode est passé', calls[0].params.mode === 'DRIVE', String(calls[0].params.mode));
  check('la trace est décodée pour l’écran', route.points.length === 3, String(route.points.length));
  check('la distance est reprise telle quelle', route.distanceMeters === 248_000, String(route.distanceMeters));
});

scenario('Le hook ne redemande jamais tout seul', (check) => {
  // Chaque appel est facturé : un retour d'arrière-plan, un regain de focus ou
  // une reconnexion ne doivent RIEN redemander. C'est écrit une seule fois,
  // dans le hook, et c'est ce que ces quatre options disent.
  const source = read('src/features/maps/useRoute.ts');
  check('pas de rappel au remontage', /refetchOnMount:\s*false/.test(source));
  check('pas de rappel au focus', /refetchOnWindowFocus:\s*false/.test(source));
  check('pas de rappel à la reconnexion', /refetchOnReconnect:\s*false/.test(source));
  check('aucune relance après un refus', /retry:\s*false/.test(source));
  check('la fraîcheur couvre le cache du serveur', /staleTime:\s*10\s*\*\s*60\s*\*\s*1000/.test(source));
  check('rien n’est demandé sans les deux positions', /enabled:\s*ready/.test(source));
});

scenario('Un refus du serveur garde son code', async (check) => {
  calls.length = 0;
  handler = (config) => failure(config, 429, { code: 'ROUTE_LIMIT_REACHED', message: 'Trop d’itinéraires demandés.' });

  let caught = null;
  try {
    await fetchRoute({ origin: YAOUNDE, destination: DOUALA, mode: 'DRIVE' });
  } catch (error) {
    caught = error;
  }

  check('une erreur d’itinéraire', caught instanceof RouteRequestError, String(caught && caught.name));
  check('le code traverse', caught && caught.code === 'ROUTE_LIMIT_REACHED', String(caught && caught.code));
  check('un seul appel, aucune relance', calls.length === 1, String(calls.length));
  check('le repli suit le code', routeFallback(caught.code).showStraightLine);
});

scenario('Une panne de réseau devient ROUTE_UNAVAILABLE', async (check) => {
  calls.length = 0;
  handler = (config) => require('./_test_bootstrap').networkFailure(config);

  let caught = null;
  try {
    await fetchRoute({ origin: YAOUNDE, destination: DOUALA, mode: 'WALK' });
  } catch (error) {
    caught = error;
  }

  check('code de repli', caught && caught.code === 'ROUTE_UNAVAILABLE', String(caught && caught.code));
  check('la ligne droite est tracée', routeFallback(caught.code).showStraightLine);
});

// ─── 6. Les points d'entrée ──────────────────────────────────────────────────

scenario('Le bouton d’un lieu mène à l’écran de trajet, pas à Google Maps', (check) => {
  const href = routeScreenHref({ latitude: DOUALA.latitude, longitude: DOUALA.longitude, label: 'Chutes de la Lobé' });
  check('vers l’écran interne', String(href).startsWith('/(maps)/route?'), String(href));
  check('la destination est passée', String(href).includes('destinationLat=4.0511'), String(href));
  check('le libellé est encodé', String(href).includes('label=Chutes'), String(href));
  check('sans position, aucun lien', routeScreenHref({ latitude: null, longitude: null }) === null);
  check('coordonnée absurde, aucun lien', routeScreenHref({ latitude: 999, longitude: 0 }) === null);
  check('un départ imposé est transmis',
    String(routeScreenHref({ ...DOUALA, origin: YAOUNDE })).includes('originLat=3.848'));
  check('isUsable reste exporté pour les appelants', isUsable(DOUALA) && !isUsable({ latitude: null, longitude: 1 }));
});

scenario('Plus aucune ouverture de Google Maps ni d’Apple Maps', (check) => {
  const directions = read('src/features/maps/directions.ts');
  check('plus de Linking', !directions.includes('Linking'), 'le module ne quitte plus l’application');
  check('plus de google.navigation', !directions.includes('google.navigation'));
  check('plus de maps.apple.com', !directions.includes('maps.apple.com'));
  check('plus de openDirections', !directions.includes('openDirections'));

  // Et les quatre points d'entrée mènent bien à l'écran interne.
  for (const [file, label] of [
    ['src/app/(places)/[id].tsx', 'la fiche d’un lieu'],
    ['src/app/(explore)/map.tsx', 'la carte des lieux'],
    ['src/app/(events)/[id].tsx', 'la fiche d’une sortie'],
    ['src/app/(create)/event-location.tsx', 'la création de sortie'],
  ]) {
    const source = read(file);
    check(`${label} ouvre l’écran de trajet`, source.includes('routeScreenHref'), file);
    check(`${label} ne pousse rien sans position`, /if \(href\) router\.push|\? <TouchableOpacity|routeHref \?/.test(source), file);
  }

  check('l’écran est déclaré dans la pile',
    read('src/app/_layout.tsx').includes('name="(maps)/route"'));
  check('l’écran existe', fs.existsSync(path.join(PROJECT_ROOT, 'src/app/(maps)/route.tsx')));
});

runAll();
