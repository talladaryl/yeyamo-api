/**
 * C5 K6 — la photo HEIC convertie AVANT l'etape des filtres.
 *
 * <p>Constat : a l'etape des filtres, l'apercu etait noir pour une photo
 * `image/heic`, alors que l'etape suivante l'affichait normalement. Cause lue
 * dans le code : l'apercu filtre passe par une texture OpenGL (expo-gl) qui
 * recoit le fichier choisi tel quel, et la conversion en JPEG n'intervenait
 * qu'a l'envoi, dans `toMediaFormData`.</p>
 *
 * <p>Ce harnais tourne contre le VRAI `features/media/media.utils.ts` et fige
 * la regle qui evite une regression : la conversion est reutilisee telle
 * quelle, et elle ne touche PAS un JPEG ou un PNG -- une story deja au bon
 * format suit exactement le meme chemin qu'avant.</p>
 *
 * Execution :  node scripts/tests/_test_heic_before_filters.js
 */

'use strict';

const fs = require('fs');
const path = require('path');
const PROJECT_ROOT = path.join(__dirname, '..', '..');

const { registerStub, createRunner, traced, traces } = require('./_test_bootstrap');

const manipulations = [];
let manipulateFailure = null;

registerStub('expo-image-manipulator', {
  __esModule: true,
  async manipulateAsync(uri, actions, options) {
    manipulations.push({ uri, actions, options });
    if (manipulateFailure) throw manipulateFailure;
    return { uri: 'file:///converted.jpg', width: 1200, height: 1600 };
  },
  SaveFormat: { JPEG: 'jpeg', PNG: 'png' },
});
registerStub('expo-file-system', { __esModule: true, File: class { constructor() { this.size = 2048; } } });

const { normalizeImageForUpload } = require(PROJECT_ROOT + '/src/features/media/media.utils.ts');

const { scenario, runAll } = createRunner();

const photo = (overrides) => ({
  uri: 'file:///IMG_0042.HEIC',
  type: 'image',
  mimeType: 'image/heic',
  fileName: 'IMG_0042.HEIC',
  width: 3024,
  height: 4032,
  fileSize: 2_400_000,
  ...overrides,
});

scenario('Une photo HEIC est convertie en JPEG', async (check) => {
  manipulations.length = 0;
  traces.length = 0;
  manipulateFailure = null;

  const prepared = await normalizeImageForUpload(photo(), 'story', 0);

  check('une conversion a eu lieu', manipulations.length === 1, String(manipulations.length));
  check('le format cible est JPEG', manipulations[0].options.format === 'jpeg', String(manipulations[0].options.format));
  check('aucune action de recadrage', Array.isArray(manipulations[0].actions) && manipulations[0].actions.length === 0);
  check('le fichier change', prepared.uri === 'file:///converted.jpg', prepared.uri);
  check('le type declare suit', prepared.mimeType === 'image/jpeg', prepared.mimeType);
  check('le nom porte l\'extension jpg', prepared.fileName.endsWith('.jpg'), prepared.fileName);
  check('les dimensions sont celles du fichier converti',
    prepared.width === 1200 && prepared.height === 1600, `${prepared.width}x${prepared.height}`);
  check('la conversion est tracee', traced('MEDIA_CONVERSION_SUCCESS').length === 1,
    JSON.stringify(traces.filter((line) => line.includes('MEDIA_'))));
});

scenario('Un JPEG et un PNG ne sont pas touches', async (check) => {
  manipulations.length = 0;
  const jpeg = photo({ uri: 'file:///photo.jpg', mimeType: 'image/jpeg', fileName: 'photo.jpg' });
  const png = photo({ uri: 'file:///photo.png', mimeType: 'image/png', fileName: 'photo.png' });

  const preparedJpeg = await normalizeImageForUpload(jpeg, 'story', 0);
  const preparedPng = await normalizeImageForUpload(png, 'story', 0);

  check('aucune conversion', manipulations.length === 0, String(manipulations.length));
  check('le JPEG est rendu tel quel', preparedJpeg === jpeg);
  check('le PNG est rendu tel quel', preparedPng === png);
});

scenario('Un HEIF est traite comme un HEIC', async (check) => {
  manipulations.length = 0;
  const prepared = await normalizeImageForUpload(
    photo({ mimeType: 'image/heif', fileName: 'IMG_0042.HEIF' }), 'story', 0);
  check('une conversion a eu lieu', manipulations.length === 1, String(manipulations.length));
  check('le resultat est un JPEG', prepared.mimeType === 'image/jpeg');
});

scenario('Une conversion impossible est dite, pas masquee', async (check) => {
  manipulations.length = 0;
  traces.length = 0;
  manipulateFailure = new Error('decoder unavailable');

  let refused = null;
  try { await normalizeImageForUpload(photo(), 'story', 0); } catch (error) { refused = error; }

  check('l\'appel echoue', refused !== null);
  check('le message est en francais et actionnable',
    Boolean(refused) && refused.message.includes('HEIC') && refused.message.includes('réessayez'), String(refused && refused.message));
  check('l\'echec est trace', traced('MEDIA_CONVERSION_ERROR').length === 1);
  manipulateFailure = null;
});

scenario('L\'ecran de story convertit AVANT d\'ouvrir les filtres', (check) => {
  const source = fs.readFileSync(path.join(PROJECT_ROOT, 'src/app/(create)/story.tsx'), 'utf8');

  check('la conversion de la publication est reutilisee',
    source.includes('normalizeImageForUpload'), 'import absent');
  check('les filtres s\'ouvrent sur le fichier converti',
    /setEditingAsset\(await normalizeImageForUpload\(/.test(source), 'l\'apercu recevrait le fichier brut');
  check('plus aucune ouverture directe des filtres sur la photo choisie',
    !/setEditingAsset\(result\.assets\[0\]\)/.test(source), 'une entree ouvre encore les filtres sans conversion');
  check('un etat de chargement couvre la conversion', source.includes('setConverting(true)'));
  check('ce chargement bloque les autres actions', /const pending = converting \|\|/.test(source));

  const editor = fs.readFileSync(
    path.join(PROJECT_ROOT, 'src/components/media/YeyamoImageFilterEditor.tsx'), 'utf8');
  // La cause : l'apercu est une texture OpenGL, pas une image du systeme.
  check('l\'apercu filtre est bien rendu par expo-gl', editor.includes("from 'expo-gl'"));
  check('la texture recoit le fichier de l\'asset', editor.includes('Asset.fromURI(asset.uri)'));
});

runAll();
