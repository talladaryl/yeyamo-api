/**
 * P2 — Les photos d'un lieu publié par un partenaire.
 *
 * <p><strong>Ce qu'on a constaté.</strong> La création d'un lieu par un
 * partenaire ne demandait AUCUNE image : quatre étapes — références, localisation,
 * contact, aperçu — et pas une seule photo. Les six lieux publiés en production
 * n'en ont donc aucune, `place_media` est vide pour chacun, et aucun écran ne
 * permettait d'en ajouter après coup.</p>
 *
 * <p>Et même si la galerie avait existé, elle ne serait allée nulle part :
 * `PlaceEventPayload` ne portait aucune image, donc `catalog_asset_media` restait
 * vide et `discovery_documents.cover_media_id` nul.</p>
 *
 * Exécution :  node scripts/tests/_test_place_photos.js
 */

'use strict';
const { emploieLaPhrase: phrase, FR } = require('./_i18n_phrase');

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const SERVER_ROOT = path.join(PROJECT_ROOT, '..');
const { createRunner } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner();

const { placeCoverFallback, categoryLabel, COVERED_CATEGORIES } =
  require(PROJECT_ROOT + '/src/features/places/place-cover.ts');

function read(relative) {
  return require('./_i18n_phrase').sourceFr(fs.readFileSync(path.join(PROJECT_ROOT, relative), 'utf8')).replace(/\r\n/g, '\n');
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
// P2 a — l'étape « Photos », et la couverture obligatoire
// ---------------------------------------------------------------------------

scenario('Le parcours partenaire a une étape « Photos »', (check) => {
  const photos = code('src/app/(partner)/add-place-photos.tsx');
  check('l\'écran existe et porte l\'étape 4 sur 5', /<Stepper currentStep=\{4\} totalSteps=\{5\} \/>/.test(photos));
  check('il utilise le sélecteur partagé', /PlacePhotosEditor/.test(photos));
  check('« Continuer » est désactivé sans couverture', /disabled=\{!hasCover\}/.test(photos));
  check('et le message est celui de la consigne', photos.includes('t(PLACE_COVER_REQUIRED_KEY)') && FR.places.addCoverPhoto === 'Ajoutez une photo de couverture');

  const step3 = code('src/app/(partner)/add-place-step3.tsx');
  check('l\'étape précédente y mène', /router\.push\('\/\(partner\)\/add-place-photos'\)/.test(step3));

  const layout = code('src/app/(partner)/_layout.tsx');
  check('la route est déclarée dans le groupe', /name="add-place-photos"/.test(layout));

  ['add-place-step1', 'add-place-step2', 'add-place-step3'].forEach((step, index) => {
    const source = code(`src/app/(partner)/${step}.tsx`);
    check(`${step} annonce ${index + 1} sur 5`,
      new RegExp(`currentStep=\\{${index + 1}\\} totalSteps=\\{5\\}`).test(source));
  });
  check('l\'aperçu est la dernière étape',
    /currentStep=\{5\} totalSteps=\{5\}/.test(code('src/app/(partner)/add-place-step4.tsx')));
});

scenario('PlaceCoverIsRequiredToPublishTest — rien ne part sans couverture', (check) => {
  const review = code('src/app/(partner)/add-place-step4.tsx');
  check('l\'aperçu refuse aussi une galerie vide', /\(placeForm\.mediaIds \?\? \[\]\)\.length === 0/.test(review));
  check('la galerie part avec le lieu', /media: \(placeForm\.mediaIds \?\? \[\]\)\.map\(/.test(review));
  check('l\'ordre est celui de la liste', /displayOrder: index,/.test(review));

  const service = serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/service/PlaceService.java');
  check('le serveur refuse de son côté', /PLACE_COVER_REQUIRED/.test(service));
  check('avec le même message', /"Ajoutez une photo de couverture"/.test(service));
  check('et il borne la galerie à cinq', /MAX_PLACE_MEDIA = 5/.test(service));

  const editor = code('src/components/places/PlacePhotosEditor.tsx');
  check('l\'application annonce la même borne', /MAX_PLACE_PHOTOS = 5/.test(editor));
  check('la première photo est la couverture', phrase(editor, 'places.cover') && FR.places.cover === 'Couverture');
  check('on peut réordonner', /const move = \(from, to\)/.test(editor) || /const move = \(from: number, to: number\)/.test(editor));
  check('et retirer', /const remove = \(index/.test(editor));
  check('aucune nouvelle dépendance de gestes', !/react-native-draggable|react-native-sortable|PanGestureHandler/.test(editor));
});

// ---------------------------------------------------------------------------
// P2 b — ExplorerSuggestionFlowHasNoImageStepTest
// ---------------------------------------------------------------------------

scenario('ExplorerSuggestionFlowHasNoImageStepTest — la suggestion reste sans image', (check) => {
  const review = code('src/app/(create)/suggest-place-review.tsx');
  check('aucun média n\'est envoyé', /mediaIds: \[\],/.test(review));

  ['suggest-place-step1', 'suggest-place-step2', 'suggest-place-details', 'suggest-place-review'].forEach((screen) => {
    const source = code(`src/app/(create)/${screen}.tsx`);
    check(`${screen} n'ouvre aucun sélecteur de média`, !/useYeyamoMediaPicker|launchImageLibraryAsync/.test(source));
    check(`${screen} n'utilise pas l'éditeur de photos`, !/PlacePhotosEditor/.test(source));
  });

  check('l\'éditeur de photos n\'est câblé que côté partenaire',
    ['src/app/(partner)/add-place-photos.tsx', 'src/app/(partner)/edit-place-photos.tsx']
      .every((screen) => /PlacePhotosEditor/.test(code(screen))));
});

// ---------------------------------------------------------------------------
// P2 c — le téléversement passe par le chemin existant
// ---------------------------------------------------------------------------

scenario('Le téléversement passe par media-service, sans route nouvelle', (check) => {
  const editor = code('src/components/places/PlacePhotosEditor.tsx');
  /*
   * G2.1 — la règle est RESSERRÉE, pas relâchée. Elle exigeait un appel direct
   * à `uploadMedia`, ce qui était précisément le défaut de R18 : l'asset partait
   * BRUT, sans réduction ni compression. L'éditeur passe maintenant par
   * `uploadPhotosInPairs`, donc par `uploadEventPhoto`, donc par
   * `prepareEventPhoto` — le même chemin que les événements, 1600 px et 0,85.
   * On vérifie les deux : qu'il passe bien par le partagé, et qu'il n'envoie
   * PLUS rien en direct.
   */
  check('il passe par le chemin partagé des partenaires',
    /uploadPhotosInPairs\(/.test(editor)
      && editor.includes("from '@/features/partner-shared/media-photos'"));
  check('il n’envoie plus l’asset brut en direct', !/uploadMedia\(\{\s*\n?\s*uri: asset\.uri/.test(editor));
  check('il ne compose aucune requête à la main', !/apiPost\(|FormData\(/.test(editor));
  check('il ne garde que les identifiants rendus',
    /results\.filter\(\(result\) => result\.mediaId\)\.map\(\(result\) => String\(result\.mediaId\)\)/
      .test(editor));
  // La liste ne doit jamais contenir une URI locale : seules les clefs de
  // progression le sont, et elles ne sortent pas de l'écran.
  check('jamais une URI locale dans la liste des médias',
    !/onChange\(\[\.\.\.mediaIds, \.\.\.uris\]\)/.test(editor));

  const api = code('src/features/places/places.api.ts');
  check('la requête de création porte des identifiants', /export interface PlaceMediaInput \{ mediaId: string;/.test(api));
  check('et jamais une URL', !/PlaceMediaInput \{[^}]*url/.test(api));
});

// ---------------------------------------------------------------------------
// P2 d — la chaîne complète
// ---------------------------------------------------------------------------

scenario('PlaceCoverReachesDiscoveryTest — la chaîne porte la couverture', (check) => {
  const payload = serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/event/PlaceEventPayload.java');
  check('l\'évènement du lieu porte la couverture', /UUID coverMediaId,/.test(payload));
  check('et la galerie', /List<UUID> mediaIds/.test(payload));
  check('jamais nulle', /mediaIds = mediaIds == null \? List\.of\(\) : List\.copyOf\(mediaIds\)/.test(payload));

  const publisher = serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/event/PlaceEventPublisher.java');
  check('elle est triée par ordre d\'affichage', /Comparator\.comparing\(media -> media\.getDisplayOrder\(\)/.test(publisher));
  check('seuls les médias identifiés partent', /filter\(media -> media\.getMediaId\(\) != null\)/.test(publisher));
  check('la couverture est la première', /mediaIds\.isEmpty\(\) \? null : mediaIds\.get\(0\)/.test(publisher));

  const consumer = serverCode('catalog-service/src/main/java/com/yeyamo_mobile/api/catalog_service/infrastructure/messaging/LegacyPlaceEventConsumer.java');
  check('le catalogue la lit', /mediaIds\(p\)/.test(consumer));
  check('une absence n\'est pas une suppression', /if\(values==null\|\|!values\.isArray\(\)\)return null;/.test(consumer));

  const asset = serverCode('catalog-service/src/main/java/com/yeyamo_mobile/api/catalog_service/domain/model/CatalogAsset.java');
  check('l\'actif a une méthode qui ne touche QUE la galerie', /public void synchronizeMedia\(List<UUID> values\)/.test(asset));
  check('elle ne touche pas le prix ni la durée',
    /synchronizeMedia\(List<UUID> values\) \{[\s\S]{0,260}?\n    \}/.test(asset)
    && !/synchronizeMedia\(List<UUID> values\) \{[\s\S]{0,260}?price/.test(asset));

  const outbox = serverCode('catalog-service/src/main/java/com/yeyamo_mobile/api/catalog_service/infrastructure/outbox/JpaCatalogOutboxAdapter.java');
  check('la synchronisation du catalogue la transmet', /payload\.put\("coverMediaId"/.test(outbox));

  const discovery = serverCode('discovery-service/src/main/java/com/yeyamo_mobile/api/discovery_service/infrastructure/messaging/DiscoveryEventConsumer.java');
  check('la découverte la recopie', /text\(p, "coverMediaId",/.test(discovery));

  const exploreApi = code('src/features/explore/explore.api.ts');
  check('la carte d\'Explorer la demande à media-service',
    /item\.coverMediaId \? mediaThumbnailUrl\(item\.coverMediaId\) : null/.test(exploreApi));
  check('aucune URL signée n\'est stockée',
    !/signedUrl|signed_url/.test(serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/service/PlaceService.java')));
});

scenario('La page du lieu lit la galerie dans l\'ordre', (check) => {
  const api = code('src/features/places/places.api.ts');
  check('elle trie par display_order', /\(left\.displayOrder \?\? 0\) - \(right\.displayOrder \?\? 0\)/.test(api));
  check('elle préfère l\'identifiant à l\'URL', /media\.mediaId \? mediaContentUrl\(media\.mediaId\) : media\.url/.test(api));
  check('elle expose les identifiants', /media_ids: mediaIds,/.test(api));

  const types = code('src/features/places/types.ts');
  check('le type les déclare', /media_ids\?: string\[\];/.test(types));
});

// ---------------------------------------------------------------------------
// P2 e — PlaceWithoutCoverShowsCategoryFallbackTest
// ---------------------------------------------------------------------------

scenario('PlaceWithoutCoverShowsCategoryFallbackTest — repli par catégorie', (check) => {
  const colors = { elevated: '#111111', textMuted: '#999999' };
  COVERED_CATEGORIES.forEach((category) => {
    const fallback = placeCoverFallback(category, colors);
    check(`${category} a son icône`, typeof fallback.icon === 'string' && fallback.icon !== 'location-outline');
    check(`${category} a un nom lisible`, categoryLabel(category).length > 0);
    check(`${category} annonce « sans photo »`, fallback.accessibilityLabel.includes('sans photo'));
  });
  check('une catégorie absente reste gérée', placeCoverFallback(null, colors).icon === 'location-outline');
  check('le fond est un jeton du thème, jamais une couleur en dur',
    placeCoverFallback('hotel', colors).backgroundColor === colors.elevated);

  const explore = strip(read('src/app/(tabs)/explore.tsx'));
  check('la section « Lieux » l\'utilise', /placeCoverFallback\(place\.category, colors(, language)?\)/.test(explore));
  const card = code('src/components/explore/TrendingPlaceCard.tsx');
  check('et la carte de « Près de vous » aussi', /placeCoverFallback\(place\.category, colors(, language)?\)/.test(card));
});

scenario('Un partenaire peut ajouter une photo à un lieu déjà publié', (check) => {
  const screen = code('src/app/(partner)/edit-place-photos.tsx');
  check('l\'écran existe', /PlacePhotosEditor/.test(screen));
  check('il passe par la route dédiée aux photos', /placesApi\.updatePlaceMedia\(/.test(screen));
  check('il part de la galerie actuelle', /place\.data\.media_ids \?\? \[\]/.test(screen));
  check('il n\'enregistre jamais une galerie vide', /disabled=\{!hasCover\}/.test(screen));

  const list = code('src/app/(partner-dashboard)/establishments.tsx');
  check('« Modifier les photos » est accessible depuis la liste',
    /Modifier les photos/.test(list) && /pathname: '\/\(partner\)\/edit-place-photos'/.test(list));

  const controller = serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/controller/PlaceController.java');
  check('la route PATCH existe', /@PatchMapping\("\/\{id\}\/media"\)/.test(controller));
  check('elle garde les contrôles de propriété', /isAdmin\(authentication\)/.test(controller));

  const service = serverCode('place-service/src/main/java/com/yeyamo_mobile/api/place_service/service/PlaceService.java');
  /*
   * MISE A JOUR AP 1.2. `applyMedia` a gagné un troisième argument, l'acteur :
   * place-service vérifie désormais auprès de media-service que chaque média
   * appartient bien à celui qui le pose (`MediaOwnershipClient`). Un admin passe
   * `null`, parce qu'il ne pose pas ses propres médias.
   */
  check('elle ne touche que la galerie',
    /updateMediaAuthorized[\s\S]{0,1200}?applyMedia\(place, media, admin \? null : actorId\)/.test(service));
  check('et elle republie l\'évènement', /updateMediaAuthorized[\s\S]{0,1400}?eventPublisher\.publishUpdated\(saved\)/.test(service));
});

runAll();
