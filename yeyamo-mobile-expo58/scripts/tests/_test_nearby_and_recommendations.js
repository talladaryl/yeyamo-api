/**
 * T2-B 5.1 et 5.2 — « Près de vous », et « Pour vous » sans recommendation-service.
 *
 * <p><strong>Cause de 5.1.</strong> Le rail « Près de vous » n'utilisait aucune
 * proximité : il lisait `useDiscoveryTrending({type:'PLACE', countryCode,
 * regionCode})`, soit les lieux en vogue du pays, et son propre sous-titre le
 * disait — « Les lieux à découvrir dans votre pays ». Le rayon
 * `local_radius_km` du profil, réglable de 1 à 500 km, n'était transmis à
 * aucune requête ; l'aide de l'écran de préférences l'écrivait noir sur blanc
 * (« BACKEND_REQUIRED »). Et côté serveur, `PlaceSummaryResponse.from` posait
 * TOUJOURS `distanceKm` à `null`, y compris sur `GET /places/nearby` où la
 * requête venait de trier par distance : aucune distance n'était affichable.</p>
 *
 * <p><strong>Cause de 5.2.</strong> Le conteneur recommendation-service n'a
 * jamais été créé en production. `GET /recommendations` répond donc 503, que le
 * client absorbait en page vide : « Pour vous » restait vide, sans erreur et
 * sans explication. Et les écrans d'aventure, servis par le même service,
 * proposaient « Créer une aventure » avant d'échouer à l'étape suivante.</p>
 *
 * Exécution :  node scripts/tests/_test_nearby_and_recommendations.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');
const { emploieLaPhrase, pourquoi } = require('./_i18n_phrase');

const { scenario, runAll } = createRunner();

const {
  formatDistanceFr,
  nearbyRadiusKm,
  DEFAULT_LOCAL_RADIUS_KM,
  MAX_NEARBY_RADIUS_KM,
} = require(PROJECT_ROOT + '/src/features/places/distance.ts');

function read(relative) {
  return fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8').replace(/\r\n/g, '\n');
}
function strip(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\{\/\*[\s\S]*?\*\/\}/g, '')
    .split('\n')
    .filter((line) => !line.trim().startsWith('//') && !line.trim().startsWith('*'))
    .join('\n');
}
const code = (relative) => strip(read(relative));
const serverCode = (relative) =>
  strip(fs.readFileSync(path.join(SERVER_ROOT, relative), 'utf8').replace(/\r\n/g, '\n'));

// ---------------------------------------------------------------------------
// 5.1 — la distance existe, et elle s'écrit en français
// ---------------------------------------------------------------------------

scenario('Le serveur renseigne enfin la distance sur l\'appel de proximité', (check) => {
  const dto = serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/dto/PlaceSummaryResponse.java');
  check('la fabrique accepte une distance', /public static PlaceSummaryResponse from\(Place place, Double distanceKm\)/.test(dto));
  check('et la pose dans la réponse', /place\.getCategory\(\) != null \? place\.getCategory\(\)\.getName\(\) : null,\n\s+distanceKm/.test(dto));
  check('sans point de référence, elle reste nulle', /from\(Place place\) \{\n\s+return from\(place, null\);/.test(dto));

  const service = serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/service/PlaceService.java');
  /*
   * F1.4 a interpose `summaryWithCard`, qui ajoute la ville et la couverture --
   * deux champs que le resume ne portait pas. La distance, elle, suit le meme
   * chemin qu'avant : seul l'appel de proximite la calcule, et la liste par ville
   * passe explicitement `null`. C'est cela qu'on mesure, pas la forme de l'appel.
   */
  check('seul l\'appel de proximité la calcule',
    /findNearby[\s\S]{0,600}summaryWithCard\(place, distanceKm\(latitude, longitude, place\), cards\)/.test(service));
  check('la liste par ville ne prétend aucune distance',
    /findByCityId[\s\S]{0,900}summaryWithCard\(place, null, cards\)/.test(service));
  check('avec la formule de Haversine déjà présente', /PlaceMatching\.distanceMetres\(latitude, longitude,/.test(service));
  check('arrondie au dixième de kilomètre', /Math\.round\(metres \/ 100\.0\) \/ 10\.0/.test(service));
});

scenario('La distance s\'écrit comme on la dit', (check) => {
  check('sous le kilomètre, des mètres', formatDistanceFr(0.85) === 'à 850 m');
  check('arrondis à 50 m, jamais au mètre près', formatDistanceFr(0.847) === 'à 850 m');
  check('jamais zéro mètre', formatDistanceFr(0.01) === 'à 50 m');
  check('au-dessus, une virgule décimale', formatDistanceFr(2.4) === 'à 2,4 km');
  check('et un point jamais', !String(formatDistanceFr(2.4)).includes('.'));
  check('à partir de dix kilomètres, pas de décimale', formatDistanceFr(23.7) === 'à 24 km');
  check('une distance absente ne s\'affiche pas', formatDistanceFr(null) === null && formatDistanceFr(undefined) === null);
  check('une valeur aberrante non plus', formatDistanceFr(-3) === null && formatDistanceFr(Number.NaN) === null);
});

scenario('Le rayon vient du profil, borné à ce que le serveur accepte', (check) => {
  check('sans valeur enregistrée, 25 km', nearbyRadiusKm(null) === DEFAULT_LOCAL_RADIUS_KM && nearbyRadiusKm(undefined) === 25);
  check('la valeur du profil est respectée', nearbyRadiusKm(8) === 8);
  // `GET /places/nearby` déclare @DecimalMax("100") : au-delà, la requête
  // échouerait en 400 au lieu d'afficher des lieux.
  check('au-delà de 100 km, elle est ramenée à 100', nearbyRadiusKm(400) === MAX_NEARBY_RADIUS_KM);
  check('une valeur absurde retombe sur le défaut', nearbyRadiusKm(0) === 25 && nearbyRadiusKm(Number.NaN) === 25);

  const controller = serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/controller/PlaceController.java');
  check('la borne du serveur est bien celle-là', /@DecimalMax\("100"\) Double radiusKm/.test(controller));
});

scenario('« Près de vous » est vraiment près de vous', (check) => {
  const explore = code('src/app/(tabs)/explore.tsx');
  // P1 e : le hook elargit desormais le rayon (25, puis 50, puis 100 km).
  check('la position est lue', /useNearbyPlacesWidening\(location\.location, localRadiusKm\)/.test(explore));
  check('le rayon du profil est transmis', /countryProfile\.data\?\.localRadiusKm/.test(explore));
  // P1 e : il nomme le rayon REELLEMENT utilise, pas celui demande.
  // T2b : la garantie est que le sous-titre nomme le rayon REELLEMENT utilise,
  // et la ville du profil a defaut -- par une cle qui existe dans les deux
  // langues, et qui recoit bien ces deux variables-la.
  check('le sous-titre nomme le rayon',
    emploieLaPhrase(explore, 'explore.home.withinRadius')
    && /explore\.home\.withinRadius', \{ km: effectiveRadiusKm \}/.test(explore),
    pourquoi(explore, 'explore.home.withinRadius'));
  check('sans position, la ville du profil prend le relais',
    emploieLaPhrase(explore, 'explore.home.placesInCity')
    && /explore\.home\.placesInCity', \{ city: profileCityName \}/.test(explore),
    pourquoi(explore, 'explore.home.placesInCity'));
    /*
   * INVERSE PAR H2 3.5, et c'est une DECISION de Daryl, pas une derive.
   *
   * Cette verification exigeait que la position ne soit JAMAIS demandee d'office.
   * Le cahier H2 3.5 demande l'inverse : « a la premiere ouverture d'Explorer,
   * demande la permission (une seule fois, avec une phrase claire). Si elle est
   * accordee, la liste se charge seule, sans appui. » La raison du changement est
   * que le bandeau a toucher laissait sans lieux proches quiconque ne le
   * remarquait pas.
   *
   * Ce qui est verifie a la place : la demande est automatique, mais UNE SEULE
   * FOIS -- c'est la garde qui remplace l'ancienne interdiction.
   */
  check('la position est demandée seule, une seule fois',
    /hasAskedForLocation\(\)/.test(explore) && /rememberLocationAsked\(\)/.test(explore)
      && /location\.requestLocation\(\)/.test(explore));
  check('un refus définitif renvoie aux réglages', /location\.settingsRequired \? location\.openSettings\(\)/.test(explore));

  const hook = code('src/features/places/usePlaces.ts');
  // H2 3.5 : la garde porte desormais sur la position ARRONDIE -- c'est elle qui
  // part au serveur, donc c'est elle qui decide si la requete a un sens.
  check('le hook reste inactif sans position', /enabled: !isDemo && coarse != null/.test(hook));
  check('le repli ville n\'est actif que sans position', /usePlacesInCity\(/.test(code('src/app/(tabs)/explore.tsx')));

  const places = code('src/app/(explore)/places.tsx');
  check('le filtre « Près de moi » n\'est plus figé à 25 km', !/radius_km: 25/.test(places) && /radius_km: nearbyRadiusKm\(localRadiusKm\)/.test(places));

  // L'aide du SEUL champ « Rayon local ». Les deux autres mentions
  // BACKEND_REQUIRED de cet écran — pays de contenu et contenus africains —
  // restent vraies : ces préférences-là ne sont toujours transmises à aucune
  // requête, et le dire reste exact.
  const radiusHelper = /helperText="([^"]*)"/.exec(code('src/app/(profile)/preferences.tsx'));
  check('l\'aide du rayon ne dit plus qu\'il est inutilisé',
    radiusHelper != null && !radiusHelper[1].includes('BACKEND_REQUIRED'));
  check('elle dit où le rayon sert', radiusHelper != null && radiusHelper[1].includes('Près de vous'));
});

scenario('Aucune coordonnée n\'est journalisée', (check) => {
  const api = read('src/features/places/places.api.ts');
  check('l\'appel de proximité ne trace rien', !/trace[A-Za-z]*Runtime\([^)]*lat/.test(api));

  const service = serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/service/PlaceService.java');
  const logs = service.split('\n').filter((line) => /log(ger)?\.(info|warn|debug|error)/.test(line));
  check('le serveur ne journalise ni latitude ni longitude',
    logs.every((line) => !/latitude|longitude|\blat\b|\blng\b/.test(line)));
});

// ---------------------------------------------------------------------------
// 5.2 — recommendation-service absent : rien ne casse, rien ne ment
// ---------------------------------------------------------------------------

scenario('« Pour vous » n\'est jamais vide ni en erreur', (check) => {
  const api = code('src/features/recommendations/recommendations.api.ts');
  check('un service absent est marqué comme tel', /degraded: true/.test(api));

  const explore = code('src/app/(tabs)/explore.tsx');
  check('le repli vient de l\'index de découverte', /forYouFallbackItems/.test(explore));
  check('le rail n\'est jamais vide', /const forYouItems = recommendationItems\.length > 0 \? recommendationItems : forYouFallbackItems;/.test(explore));
  check('le sous-titre dit la vérité',
    emploieLaPhrase(explore, 'explore.home.trendingWhileWaiting'),
    pourquoi(explore, 'explore.home.trendingWhileWaiting'));
  check('seule une panne des deux sources est une erreur', /isError=\{recommendations\.isError && trendNearby\.isError\}/.test(explore));
  check('le repli est signalé comme provisoire', /PROVISOIRE \(T2-B 5\.2\)/.test(read('src/app/(tabs)/explore.tsx')));
});

scenario('Les aventures disparaissent proprement quand le service est absent', (check) => {
  const probe = code('src/features/explore/adventure.availability.ts');
  check('une seule sonde, partagée et mise en cache', /queryKey: \['adventure-plans', 'availability'\]/.test(probe) && /staleTime: 300_000/.test(probe));
  check('un 503 vaut « absent »', /isServiceUnavailable\(probe\.error\)/.test(probe));
  check('un 401 ou un 403 ne dit rien du service', /absent \? 'absent' : 'available'/.test(probe));

  const explore = code('src/app/(tabs)/explore.tsx');
  check('l\'entrée « Créer une aventure » disparaît', /adventureAvailable \? <CreateMenuAction icon="compass-outline"/.test(explore));
  check('et le menu ne la promet plus',
    /adventureAvailable \? t\('explore\.home\.actionsHint'\)/.test(explore)
    && emploieLaPhrase(explore, 'explore.home.actionsHint'),
    pourquoi(explore, 'explore.home.actionsHint'));

  const adventure = code('src/app/(explore)/adventure.tsx');
  check('un lien direct est arrêté avant les quatre étapes', /if \(adventureAvailability === 'absent'\)/.test(adventure));
  check('avec un message, pas une erreur',
    emploieLaPhrase(adventure, 'adventure.unavailableMessage')
    || emploieLaPhrase(adventure, 'adventure.unavailable'),
    pourquoi(adventure, 'adventure.unavailable'));

  const plannings = code('src/app/(profile)/plannings.tsx');
  check('« Réessayer » disparaît quand il ne peut rien changer',
    /plansQuery\.isError && adventureAvailability === 'absent'/.test(plannings)
    && /plansQuery\.isError && adventureAvailability !== 'absent' \? <ErrorState/.test(plannings));
});

scenario('Le contrat de recommendation-service est celui que l\'application attend', (check) => {
  const controller = serverCode('recommendation-service/src/main/java/com/yeyamo_mobile/api/recommendation_service/infrastructure/web/RecommendationController.java');
  check('la route est bien celle appelée', /@RequestMapping\("\/api\/v1\/recommendations"\)/.test(controller));
  check('les paramètres portent les noms envoyés', /name = "lat"/.test(controller) && /name = "lng"/.test(controller) && /name = "ctx"/.test(controller));
  check('les langues voyagent en une seule chaîne', /languageCodes\.split\(","\)/.test(controller));

  const page = serverCode('recommendation-service/src/main/java/com/yeyamo_mobile/api/recommendation_service/application/RecommendationPage.java');
  check('la page a la forme déclarée côté application',
    /record RecommendationPage\(int page,int size,boolean hasNext,List<RecommendationItem>items,Instant generatedAt\)/.test(page));

  const kinds = serverCode('recommendation-service/src/main/java/com/yeyamo_mobile/api/recommendation_service/domain/CandidateKind.java');
  const discovery = code('src/features/discovery/discovery.types.ts');
  ['DESTINATION', 'PLACE', 'EXPERIENCE', 'EVENT', 'CONTENT', 'ARTWORK', 'ARTISAN', 'CULTURE', 'LANGUAGE', 'TRADITION'].forEach((kind) => {
    check(`${kind} existe des deux côtés`, kinds.includes(kind) && discovery.includes(`'${kind}'`));
  });
});

runAll();
