/**
 * G2.1 — les photos d'un lieu passent par le MÊME préparateur que celles d'un
 * événement, et partent deux par deux.
 *
 * <p><strong>Ce que la recette a mesuré.</strong> De 26 à 89 secondes par photo
 * sur le parcours lieu, et une coupure `ERR_NETWORK` (R18, R22, R24), contre 6 à
 * 10 secondes sur le parcours événement. Deux causes, cumulées.</p>
 *
 * <p><strong>L'image partait BRUTE.</strong>
 * `PlacePhotosEditor.add` passait `asset.uri` directement à `uploadMedia`, sans
 * la moindre préparation : un HEIC d'iPhone converti en JPEG PLEINE TAILLE, donc
 * plusieurs mégaoctets. Le parcours événement, lui, passe par
 * `prepareEventPhoto`, qui réduit à 1600 px et compresse à 0,85.</p>
 *
 * <p><strong>Et les envois étaient en SÉRIE.</strong> Une boucle `for` avec un
 * `await` : cinq photos prenaient la somme de leurs temps.</p>
 *
 * <p><strong>Ce que ce harnais vérifie, et comment.</strong> Le limiteur de
 * parallélisme est du JavaScript pur : il est CONDUIT, avec de vrais envois
 * simulés dont on mesure le nombre en vol. Les options du sélecteur et le
 * passage par le préparateur partagé, eux, sont vérifiés sur la source — un
 * composant React ne se charge pas dans ce harnais.</p>
 *
 * Exécution :  node scripts/tests/_test_place_and_event_pickers_share_options.js
 */

'use strict';
const { emploieLaPhrase: phrase, FR } = require('./_i18n_phrase');

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');
const { createRunner, registerStub } = require('./_test_bootstrap');

const { scenario, runAll } = createRunner('PlaceAndEventMediaPickersShareOptionsTest');

/*
 * `media-photos.ts` touche le selecteur de medias, le manipulateur d'images et
 * le systeme de fichiers. Le LIMITEUR, lui, est du JavaScript pur : c'est lui
 * qu'on conduit, dans sa vraie version.
 */
registerStub('react-native', {
  __esModule: true,
  TurboModuleRegistry: { get: () => null, getEnforcing: () => null },
  Platform: { OS: 'ios', select: (choices) => choices.ios },
});
registerStub('expo-image-picker', {
  __esModule: true,
  MediaTypeOptions: { Images: 'Images', Videos: 'Videos' },
  launchImageLibraryAsync: async () => ({ canceled: true }),
  launchCameraAsync: async () => ({ canceled: true }),
  requestMediaLibraryPermissionsAsync: async () => ({ granted: true }),
  requestCameraPermissionsAsync: async () => ({ granted: true }),
});
registerStub('expo-image-manipulator', {
  __esModule: true,
  manipulateAsync: async (uri) => ({ uri, width: 1600, height: 1200 }),
  SaveFormat: { JPEG: 'jpeg' },
});
registerStub('expo-file-system', {
  __esModule: true,
  File: class { constructor() { this.size = null; } },
});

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

const EDITOR = 'src/components/places/PlacePhotosEditor.tsx';
const SHARED = 'src/features/partner-shared/media-photos.ts';

scenario('Les photos d’un lieu passent par le préparateur PARTAGÉ', (check) => {
  const editor = code(EDITOR);
  check('l’éditeur importe le module partagé',
    editor.includes("from '@/features/partner-shared/media-photos'"));
  check('il envoie par uploadPhotosInPairs', /uploadPhotosInPairs\(/.test(editor));

  /*
   * LA regle de ce test : l'asset brut ne doit plus JAMAIS partir directement.
   * C'etait `uploadMedia({ uri: asset.uri, ... })`.
   */
  check('plus aucun envoi direct de l’asset brut',
    !/uploadMedia\(\{\s*\n?\s*uri: asset\.uri/.test(editor), 'uploadMedia(asset.uri) subsiste');
  check('plus de boucle d’envoi en série',
    !/for \(const asset of picked\.assets/.test(editor));
});

scenario('Le préparateur réduit et compresse, et c’est le même pour les deux', (check) => {
  const shared = code(SHARED);
  check('il réduit', /resize: \{ width: MAX_EDGE_PIXELS \}/.test(shared));
  check('il compresse', /compress: JPEG_QUALITY/.test(shared));
  check('il sort du JPEG', /format: SaveFormat\.JPEG/.test(shared));
  check('la borne est 1600 px', /MAX_EDGE_PIXELS = 1600/.test(shared));
  check('la qualité est 0,85', /JPEG_QUALITY = 0\.85/.test(shared));

  // Une seule definition : une regle recopiee est une regle qui diverge.
  const editor = code(EDITOR);
  check('l’éditeur ne redéfinit aucune de ces bornes',
    !/MAX_EDGE_PIXELS\s*=|JPEG_QUALITY\s*=|manipulateAsync/.test(editor));
});

scenario('Les options du sélecteur sont celles des événements', (check) => {
  const editor = code(EDITOR);
  const shared = code(SHARED);
  for (const option of ['allowsEditing: false', 'quality: 1', 'exif: false']) {
    check(`l’éditeur de lieu : ${option}`, editor.includes(option), option);
    check(`le parcours événement : ${option}`, shared.includes(option), option);
  }
  /*
   * `exif: false` manquait, et ce n'est pas un detail de performance : l'EXIF
   * d'une photo porte la position GPS de la prise de vue.
   */
  check('exif: false est bien dans l’éditeur de lieu', /exif: false/.test(editor));
});

scenario('Deux envois à la fois, jamais plus', async (check) => {
  const { uploadPhotosInPairs, mapWithConcurrency, UPLOAD_CONCURRENCY } =
    require(PROJECT_ROOT + '/' + SHARED);
  check('la limite annoncée est deux', UPLOAD_CONCURRENCY === 2, String(UPLOAD_CONCURRENCY));

  /*
   * Le limiteur est CONDUIT, pas simule : on compte combien de taches sont en
   * vol au meme instant. L'envoyeur est injecte, ce qui rend cette mesure
   * possible sans reseau et sans remplacer de module.
   */
  let inFlight = 0;
  let peak = 0;
  const order = [];
  const results = await uploadPhotosInPairs(
    ['a', 'b', 'c', 'd', 'e'],
    () => undefined,
    async (uri) => {
      inFlight += 1;
      peak = Math.max(peak, inFlight);
      order.push(uri);
      await new Promise((resolve) => setTimeout(resolve, 5));
      inFlight -= 1;
      return `media-${uri}`;
    },
  );

  check('les cinq photos sont traitées', results.length === 5, String(results.length));
  check('chacune rend son identifiant',
    results.every((result, index) => result.mediaId === `media-${'abcde'[index]}`),
    JSON.stringify(results));
  check('jamais plus de deux en vol', peak <= 2, `pic = ${peak}`);
  check('et au moins deux, sinon c’est resté en série', peak >= 2, `pic = ${peak}`);
  check('l’ordre d’attaque suit la sélection', order.slice(0, 2).sort().join('') === 'ab',
    order.join(''));

  // Le limiteur generique tient la meme promesse pour n'importe quelle limite.
  let soloPeak = 0;
  let solo = 0;
  await mapWithConcurrency([1, 2, 3, 4], 1, async () => {
    solo += 1;
    soloPeak = Math.max(soloPeak, solo);
    await new Promise((resolve) => setTimeout(resolve, 2));
    solo -= 1;
  });
  check('une limite de 1 reste bien en série', soloPeak === 1, `pic = ${soloPeak}`);
  check('une liste vide ne bloque pas',
    (await mapWithConcurrency([], 2, async () => 1)).length === 0);
});

scenario('Un échec n’emporte pas les autres photos', async (check) => {
  const { uploadPhotosInPairs } = require(PROJECT_ROOT + '/' + SHARED);

  const results = await uploadPhotosInPairs(
    ['a', 'b', 'c', 'd'],
    () => undefined,
    async (uri) => {
      if (uri === 'c') throw new Error('réseau coupé');
      return `media-${uri}`;
    },
  );

  check('les quatre sont rendues', results.length === 4, String(results.length));
  check('trois ont réussi', results.filter((result) => result.mediaId).length === 3,
    JSON.stringify(results));
  check('la fautive est nommée, sans identifiant',
    results.find((result) => result.uri === 'c').mediaId === null);
  // Perdre une photo sur quatre vaut mieux que perdre les quatre.
  check('les suivantes sont bien parties malgré l’échec',
    results.find((result) => result.uri === 'd').mediaId === 'media-d');
});

scenario('La progression est rendue compte par photo', (check) => {
  const shared = code(SHARED);
  check('le limiteur rend compte par URI',
    /onPhotoProgress: \(uri: string, ratio: number\) => void/.test(shared));
  check('et il signale la fin de chaque photo',
    /onPhotoProgress\(uri, 1\)/.test(shared));

  const editor = code(EDITOR);
  check('l’éditeur garde la progression par URI',
    /const \[progress, setProgress\] = useState<Record<string, number>>/.test(editor));
  check('il la met à jour pendant l’envoi',
    /setProgress\(\(current\) => \(\{ \.\.\.current, \[uri\]: ratio \}\)\)/.test(editor));
  check('et il affiche un décompte lisible', /\$\{pending\.done\}\/\$\{pending\.total\}/.test(editor));
});

scenario('L’ajout de couverture se nomme comme pour un événement', (check) => {
  const editor = code(EDITOR);
  check('la première photo s’annonce comme la couverture',
    phrase(editor, 'places.addCover') && FR.places.addCover === 'Ajouter la couverture');
  check('les suivantes comme des photos', phrase(editor, 'places.addPhoto') && FR.places.addPhoto === 'Ajouter une photo');
  check('et la caméra reste proposée', phrase(editor, 'places.takePhoto') && FR.places.takePhoto === 'Prendre une photo');
});

runAll();
