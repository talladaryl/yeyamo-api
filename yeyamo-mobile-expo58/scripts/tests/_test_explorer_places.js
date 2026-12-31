/**
 * P1 — Les lieux dans Explorer : la chaîne, les sections, la mise en page.
 *
 * <p><strong>Les deux causes racines, mesurées en production le 27/12.</strong></p>
 *
 * <ol>
 *   <li><strong>Serveur.</strong> `JpaCatalogOutboxAdapter.append` ne mettait ni
 *   `latitude` ni `longitude` dans la charge utile de
 *   `catalog.asset.synchronized`, et `DiscoveryEventConsumer:37` appelait une
 *   surcharge de `DiscoveryDocument` qui passait `null` pour `countryCode`. Les
 *   sept documents PLACE avaient donc `country_code` VIDE et `location` NULLE,
 *   alors que `catalog_assets` portait `CM` et des coordonnées. La recherche
 *   filtre sur le pays (`SpringDiscoveryDocumentRepository:45`) et « Près de
 *   vous » exige `d.location is not null` (`:87`).</li>
 *
 *   <li><strong>Mobile.</strong> `TrendRail` ne rendait ses enfants QUE si
 *   `isDemo` : `showChildren = isDemo && Boolean(children)`. Or « Près de vous »
 *   passe ses vraies cartes en enfants et met `items` à `undefined` dès qu'il en
 *   a. En production, les deux conditions étaient donc fausses et le rail
 *   affichait « Aucun contenu disponible » alors qu'il tenait des lieux prêts à
 *   afficher. Cette cause-là est indépendante du serveur : elle aurait vidé la
 *   section même avec un index parfait.</li>
 * </ol>
 *
 * Exécution :  node scripts/tests/_test_explorer_places.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');
const { emploieLaPhrase, pourquoi } = require('./_i18n_phrase');

const { scenario, runAll } = createRunner();

const { discoveryTypeLabel, LABELLED_DISCOVERY_TYPES } =
  require(PROJECT_ROOT + '/src/features/discovery/discovery.labels.ts');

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
// P1 a — la chaîne porte le pays et la position
// ---------------------------------------------------------------------------

scenario('La charge utile du catalogue porte le pays, la position et la couverture', (check) => {
  const outbox = serverCode(
    'catalog-service/src/main/java/com/yeyamo_mobile/api/catalog_service/infrastructure/outbox/JpaCatalogOutboxAdapter.java');
  check('la latitude y est', /payload\.put\("latitude",/.test(outbox));
  check('la longitude aussi', /payload\.put\("longitude",/.test(outbox));
  check('le pays y était déjà', /payload\.put\("countryCode", asset\.getCountryCode\(\)\)/.test(outbox));
  check('la couverture est le premier média', /payload\.put\("coverMediaId", mediaIds\.isEmpty\(\) \? null : mediaIds\.get\(0\)\)/.test(outbox));
  check('et la description, qui nourrit la recherche', /payload\.put\("description", asset\.getDescription\(\)\)/.test(outbox));
});

scenario('Le consommateur de découverte recopie les quatre champs', (check) => {
  const consumer = serverCode(
    'discovery-service/src/main/java/com/yeyamo_mobile/api/discovery_service/infrastructure/messaging/DiscoveryEventConsumer.java');
  check('le pays est lu', /text\(p, "countryCode",/.test(consumer));
  check('la position est lue', /number\(p,"latitude"\)/.test(consumer) && /number\(p,"longitude"\)/.test(consumer));
  check('la couverture est lue', /text\(p, "coverMediaId",/.test(consumer));
  check('la description est lue', /text\(p, "description",/.test(consumer));

  const document = serverCode(
    'discovery-service/src/main/java/com/yeyamo_mobile/api/discovery_service/domain/model/DiscoveryDocument.java');
  check('la forme du catalogue porte enfin le pays',
    /Instant publishedAt, Instant updatedAt,\n\s+String countryCode, String externalId, String coverMediaId\)/.test(document));
});

scenario('La colonne location se déduit des coordonnées, jamais écrite à la main', (check) => {
  const migration = fs.readFileSync(path.join(SERVER_ROOT,
    'discovery-service/src/main/resources/db/migration/V1__discovery_schema.sql'), 'utf8');
  check('location est une colonne calculée', /location geometry\(Point, 4326\) GENERATED ALWAYS AS/.test(migration));
  check('en SRID 4326, longitude en premier', /ST_SetSRID\(ST_MakePoint\(longitude, latitude\), 4326\)/.test(migration));

  const backfill = serverCode(
    'discovery-service/src/main/java/com/yeyamo_mobile/api/discovery_service/infrastructure/backfill/CountryAndPositionBackfill.java');
  check('le rattrapage n\'écrit pas location', !/setLocation\(/.test(backfill));
  check('il écrit les deux nombres ensemble',
    /setLatitude\(reference\.latitude\(\)\);\n\s+document\.setLongitude\(reference\.longitude\(\)\)/.test(backfill));
});

scenario('Le rattrapage de pays et de position ne remplit que les vides', (check) => {
  const backfill = serverCode(
    'discovery-service/src/main/java/com/yeyamo_mobile/api/discovery_service/infrastructure/backfill/CountryAndPositionBackfill.java');
  check('il a sa propre marque', /RUN_ID = "discovery\.country_position_backfill\.v1"/.test(backfill));
  check('il ne touche que les documents du catalogue',
    /queryParam\("source", "place-service"\)/.test(backfill));
  check('il ne réécrit jamais une valeur posée', /blank\(document\.getCountryCode\(\)\)/.test(backfill));
  check('il ne touche ni source_id ni external_id',
    !/setSourceId\(/.test(backfill) && !/setExternalId\(/.test(backfill));
  check('il réessaie seul', /scheduleRetry\(attempt, failure\.getClass\(\)\.getSimpleName\(\)\)/.test(backfill));

  const repository = serverCode(
    'discovery-service/src/main/java/com/yeyamo_mobile/api/discovery_service/infrastructure/postgis/SpringDiscoveryDocumentRepository.java');
  check('la requête vise un pays vide OU nul',
    /d\.countryCode is null or d\.countryCode = '' or d\.latitude is null/.test(repository));
});

scenario('La route interne rend la projection élargie, sans entité', (check) => {
  const reference = serverCode(
    'catalog-service/src/main/java/com/yeyamo_mobile/api/catalog_service/application/projection/CatalogAssetReference.java');
  check('le pays et la position sont dans le DTO',
    /String countryCode, Double latitude, Double longitude/.test(reference));
  check('toujours aucun nom ni adresse',
    !/String name/.test(reference) && !/String address/.test(reference));

  const repository = serverCode(
    'catalog-service/src/main/java/com/yeyamo_mobile/api/catalog_service/infrastructure/persistence/SpringDataCatalogAssetRepository.java');
  check('la requête reste une projection à constructeur',
    /select new com\.yeyamo_mobile\.api\.catalog_service\.application\.projection\.CatalogAssetReference\(/.test(repository));
  check('elle lit le pays et la position', /a\.countryCode, a\.latitude, a\.longitude\)/.test(repository));
});

// ---------------------------------------------------------------------------
// P1 b — le statut du lieu redevient celui du catalogue
// ---------------------------------------------------------------------------

scenario('Un rattrapage remet le catalogue en phase avec le statut du lieu', (check) => {
  const resync = serverCode(
    'place-service/src/main/java/com/yeyamo_mobile/api/place_service/event/PlaceCatalogStatusResyncBackfill.java');
  check('sa marque est distincte', /RUN_ID = "place\.catalog_status_resync\.v1"/.test(resync));
  check('il republie TOUS les lieux, pas les seuls publiés', /places\.findAll\(\)/.test(resync));
  check('il ne modifie aucun lieu', !/places\.save\(/.test(resync) && !/setStatus\(/.test(resync));
  check('le journal ne porte qu\'un compte',
    resync.split('\n').filter((line) => /log\.(info|warn)/.test(line))
      .every((line) => !/getName|getAddress|place\.get/.test(line)));

  const service = serverCode(
    'catalog-service/src/main/java/com/yeyamo_mobile/api/catalog_service/application/CatalogAssetService.java');
  check('la branche de mise à jour vérifie enfin l\'unicité du slug',
    /existsBySlugAndIdNot\(desiredSlug,asset\.getId\(\)\)/.test(service));
});

// ---------------------------------------------------------------------------
// P1 c — la section « Lieux »
// ---------------------------------------------------------------------------

scenario('Explorer a une section « Lieux » sous « Pour vous »', (check) => {
  const explore = read('src/app/(tabs)/explore.tsx');
  // T2b : les trois titres sont des cles. L'ORDRE des sections reste la
  // garantie ; seule la facon de les reperer change.
  const forYou = explore.indexOf("explore.home.forYou");
  const places = explore.indexOf("explore.lists.placesTitle");
  const nearby = explore.indexOf("explore.home.nearYou");
  check('la section existe', places > 0);
  check('elle est APRÈS « Pour vous »', forYou > 0 && places > forYou);
  check('et AVANT « Près de vous »', nearby > 0 && places < nearby);

  const stripped = strip(explore);
  check('ses cartes ont la forme de celles des offres',
    /className="mr-3 w-56 overflow-hidden rounded-2xl border"/.test(stripped));
  check('la couverture est en haut', /height: 96/.test(stripped));
  check('le défilement est horizontal', /<ScrollView horizontal showsHorizontalScrollIndicator=\{false\}>/.test(stripped));
  check('« Voir tout » ouvre la recherche filtrée sur les lieux',
    /params: \{ type: 'PLACE' \}/.test(stripped));
  check('un appui ouvre la page du lieu', /router\.push\(`\/\(places\)\/\$\{place\.id\}`\)/.test(stripped));
});

scenario('Un lieu sans photo reçoit le repli plat de sa catégorie', (check) => {
  const explore = strip(read('src/app/(tabs)/explore.tsx'));
  /*
   * T2b.1 : `placeCoverFallback` et `categoryLabel` prennent desormais la
   * LANGUE. Ce que la regle garantit ne change pas -- la carte passe par le
   * module partage et n'invente pas son repli -- donc le motif accepte
   * l'argument, au lieu de figer une signature.
   */
  check('le repli vient du module partagé',
    /placeCoverFallback\(place\.category, colors(, language)?\)/.test(explore));
  check('jamais un cadre vide', /accessibilityLabel=\{fallback\.accessibilityLabel\}/.test(explore));
  check('aucun dégradé dans la carte d\'un lieu',
    !/LinearGradient[\s\S]{0,200}PlaceRailCard/.test(explore));

  const cover = require(PROJECT_ROOT + '/src/features/places/place-cover.ts');
  const colors = { elevated: '#111111', textMuted: '#999999' };
  check('une catégorie connue a son icône', cover.placeCoverFallback('hotel', colors).icon === 'bed');
  check('une catégorie inconnue retombe sur l\'épingle',
    cover.placeCoverFallback('inconnue', colors).icon === 'location-outline');
  check('le fond est un jeton du thème', cover.placeCoverFallback('hotel', colors).backgroundColor === colors.elevated);
});

// ---------------------------------------------------------------------------
// P1 d — « Pour vous » n'est jamais vide quand le pays a du contenu
// ---------------------------------------------------------------------------

scenario('« Pour vous » se replie sur les lieux ET les événements', (check) => {
  const explore = strip(read('src/app/(tabs)/explore.tsx'));
  check('les événements entrent dans le repli', /\.\.\.upcomingEventItems,/.test(explore));
  check('les lieux viennent en premier',
    explore.indexOf('...(trendNearby.data?.items ?? []),') < explore.indexOf('...upcomingEventItems,'));
  check('ils sont traduits en découvertes', /upcomingEvents\.slice\(0, 4\)\.map\(eventAsDiscoveryItem\)/.test(explore));

  const mapper = code('src/features/events/event-as-discovery.ts');
  check('la navigation passe par l\'identifiant réel', /externalId: id,/.test(mapper));
  check('le type reste EVENT', /type: 'EVENT',/.test(mapper));
  check('rien n\'est inventé', /categoryCode: null,/.test(mapper) && /countryCode: null,/.test(mapper));
});

// ---------------------------------------------------------------------------
// P1 e — « Près de vous » élargit, puis se replie
// ---------------------------------------------------------------------------

scenario('Le rayon s\'élargit avant de conclure qu\'il n\'y a rien', (check) => {
  const api = code('src/features/places/places.api.ts');
  check('trois rayons, dans l\'ordre', /\[nearbyRadiusKm\(startRadiusKm\), 50, MAX_NEARBY_RADIUS_KM\]/.test(api));
  check('le premier qui rend quelque chose gagne', /if \(items\.length > 0\)/.test(api));
  check('le rayon utilisé est rendu à l\'appelant', /return \{ places: items\.map\(basePlace\), radiusKm \}/.test(api));
  check('aucun rayon en double', /new Set\(/.test(api));

  const hook = code('src/features/places/usePlaces.ts');
  check('le hook reste inactif sans position', /enabled: !isDemo && coarse != null/.test(hook));
  check('la position est arrondie avant de partir', /coarsePosition\(position\)/.test(hook));
});

scenario('Sans position, la section se replie sur la région PUIS le pays', (check) => {
  const explore = strip(read('src/app/(tabs)/explore.tsx'));
  check('les trois niveaux sont explicites',
    /if \(nearbyCards\.length > 0\) return nearbyCards;/.test(explore)
    && /if \(filteredTrendingPlaces\.length > 0\) return filteredTrendingPlaces\.slice\(0, 8\);/.test(explore)
    && /return trendingPlaces\.slice\(0, 8\);/.test(explore));
  check('le sous-titre dit lequel a servi',
    /scopeLabel \?\? t\('explore\.home\.placesToDiscover'\)/.test(explore)
    && emploieLaPhrase(explore, 'explore.home.placesToDiscover'),
    pourquoi(explore, 'explore.home.placesToDiscover'));

  const consent = require(PROJECT_ROOT + '/src/features/explore/location-consent.ts');
  check('la région passe avant le pays',
    consent.nearbyScope({ hasPosition: false, regionCode: '02', countryCode: 'CM' }).kind === 'region');
  check('le pays est le dernier recours',
    consent.nearbyScope({ hasPosition: false, regionCode: null, countryCode: 'CM' }).kind === 'country');
});

/**
 * La cause purement mobile : les enfants n'étaient rendus qu'en démonstration.
 *
 * <p>C'est la vérification qui rougit sur le code d'avant : la condition
 * contenait `isDemo &&`.</p>
 */
scenario('Un rail affiche ses vraies cartes hors démonstration', (check) => {
  const explore = strip(read('src/app/(tabs)/explore.tsx'));
  const condition = /const showChildren = ([^;]+);/.exec(explore);
  check('la condition existe', condition != null);
  check('elle ne dépend plus du mode démonstration', condition != null && !/isDemo/.test(condition[1]));
  check('les items restent prioritaires', condition != null && /!showDiscovery/.test(condition[1]));
  check('un tableau vide ne compte pas pour du contenu',
    condition != null && /filter\(Boolean\)\.length > 0/.test(condition[1]));
});

// ---------------------------------------------------------------------------
// P1 f — mise en page
// ---------------------------------------------------------------------------

scenario('Rien ne reste sous la barre ni sous le bouton flottant', (check) => {
  const explore = strip(read('src/app/(tabs)/explore.tsx'));
  check('les mesures du bouton sont nommées', /const FAB_SIZE = 56;/.test(explore) && /const FAB_BOTTOM_GAP = 12;/.test(explore));
  check('la marge basse dégage la barre ET le bouton',
    /paddingBottom: tabBarHeight \+ FAB_BOTTOM_GAP \+ FAB_SIZE \+ 16/.test(explore));
  check('le bouton se pose avec les mêmes mesures',
    /bottom: tabBarHeight \+ FAB_BOTTOM_GAP,/.test(explore) && /height: FAB_SIZE,/.test(explore));
  check('la hauteur de barre vient de tabBarMetrics', /useYeyamoTabBarHeight\(\)/.test(explore));

  const metrics = code('src/components/navigation/tabBarMetrics.ts');
  check('elle inclut la zone de sécurité', /obstruction: bottom \+ TAB_BAR_HEIGHT \+ TAB_BAR_CONTENT_GAP/.test(metrics));
  check('et la marge basse minimale', /Math\.max\(safeAreaBottom, TAB_BAR_MIN_BOTTOM\)/.test(metrics));
});

scenario('Le bouton « + » d\'Explorer ne double pas celui de la barre', (check) => {
  const tabs = code('src/app/(tabs)/_layout.tsx');
  check('le « + » de la barre mène au choix de création',
    /router\.push\(user\?\.user_type === 'partner' \? '\/\(partner\)\/choice' : '\/\(create\)\/choice'\)/.test(tabs));

  const explore = strip(read('src/app/(tabs)/explore.tsx'));
  check('celui d\'Explorer ouvre ses deux actions propres',
    /onCreateAdventure/.test(explore) && /onSuggestPlace/.test(explore));
  check('la suggestion de lieu n\'a pas d\'autre accès',
    /router\.push\('\/\(create\)\/suggest-place-step1'\)/.test(explore));
});

// ---------------------------------------------------------------------------
// P1 a (mobile) — plus aucun code brut dans les résultats
// ---------------------------------------------------------------------------

scenario('La recherche n\'affiche plus de code technique', (check) => {
  check('chaque type a un nom', LABELLED_DISCOVERY_TYPES.length === 10);
  check('PLACE devient « Lieu »', discoveryTypeLabel('PLACE') === 'Lieu');
  check('ARTWORK devient « Œuvre »', discoveryTypeLabel('ARTWORK') === 'Œuvre');
  check('un type inconnu reste lisible', discoveryTypeLabel('ZZZ') === 'Découverte');
  check('et une valeur absente aussi', discoveryTypeLabel(null) === 'Découverte' && discoveryTypeLabel(undefined) === 'Découverte');

  const search = strip(read('src/app/(explore)/search.tsx'));
  check('la carte affiche le nom, pas le code', /discoveryTypeLabel\(item\.type\)/.test(search));
  check('le code de région a disparu de la ligne de localisation',
    !/\[item\.city, item\.regionCode, item\.countryCode\]/.test(search));
  /*
   * T2b : « écrit en français » devient « écrit en toutes lettres ». La garantie
   * est qu'un statut VERIFIED donne un MOT et non le code technique -- dans les
   * deux langues, ce que la phrase française seule ne prouvait pas.
   */
  check('le statut de vérification est écrit en toutes lettres',
    /item\.verificationStatus === 'VERIFIED' \?[\s\S]{0,160}explore\.lists\.verified/.test(search)
    && emploieLaPhrase(search, 'explore.lists.verified')
    && !/>\s*VERIFIED\s*</.test(search),
    pourquoi(search, 'explore.lists.verified'));
});

runAll();
